package app.potoq.core.data.viewer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.AlbumScopes
import app.potoq.core.data.library.CHANGE_THROTTLE_MS
import app.potoq.core.data.library.TimelineQueries
import app.potoq.core.data.library.filterChanges
import app.potoq.core.data.library.throttleLatest
import app.potoq.core.data.library.toItem
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.MediaFlagDao
import app.potoq.core.database.user.MediaFlagEntity
import app.potoq.core.database.user.SentRecordDao
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.media.motion.MotionPhotos
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.MotionCodes
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SentRecord
import app.potoq.core.model.ViewerContext
import app.potoq.core.database.write
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * 뷰어(SC-02)·정보 패널(L-17). 넘길 목록은 진입 화면과 같은 순서:
 * 타임라인/앨범 = 조건 그대로 최신순, 정해진 목록 = 그 순서(지워진 것만 빠짐), 휴지통 = 휴지통 순서, 검색 = 결과 순서.
 * 글자(OCR)는 코어 A 담당이라 여기서는 null(코어 A 가 ocr_text 를 넣으면 이 메서드를 채운다).
 */
@Singleton
class RealViewerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: PotoqDatabase,
    private val dao: MediaDao,
    private val flags: MediaFlagDao,
    private val sent: SentRecordDao,
    private val scopes: AlbumScopes,
    private val syncer: MediaSyncer,
    private val search: Provider<SearchRepository>,
    private val clock: Clock,
    private val motionPhotos: MotionPhotos,
) : ViewerRepository {

    private val queries = TimelineQueries(dao)

    /** 목록 하나 = (전체 수, 범위 읽기). */
    private interface Listing {
        suspend fun count(): Int
        suspend fun load(offset: Int, limit: Int): List<MediaItem>
        suspend fun indexOf(ref: MediaRef): Int?
    }

    /** [searchRefs] 를 받으면 검색을 다시 돌리지 않는다(뷰어를 넘기는 동안 결과 순서가 바뀌지 않게). */
    private suspend fun listingOf(ctx: ViewerContext, searchRefs: List<MediaRef>? = null): Listing = when (ctx) {
        is ViewerContext.Timeline -> filterListing(ctx.filter)
        is ViewerContext.Refs -> refsListing(ctx.refs)
        is ViewerContext.Search -> refsListing(searchRefs ?: searchRefs(ctx))
        is ViewerContext.Trash -> trashListing()
        is ViewerContext.Foreign -> refsListing(emptyList())
    }

    private suspend fun filterListing(filter: MediaFilter): Listing {
        val scope = scopes.of(filter.album)
        return object : Listing {
            override suspend fun count() = queries.count(filter, scope)
            override suspend fun load(offset: Int, limit: Int) = queries.page(filter, scope, offset, limit).map { it.toItem() }
            override suspend fun indexOf(ref: MediaRef) = queries.positionOf(filter, scope, ref)
        }
    }

    private fun refsListing(refs: List<MediaRef>): Listing = object : Listing {
        private var cached: List<MediaItem>? = null
        private suspend fun items(): List<MediaItem> = cached ?: run {
            val byId = refs.map { it.id }.chunked(900).flatMap { dao.byIds(it) }
                .filter { it.volumePresent && !it.isTrashed }.associateBy { it.id }
            refs.mapNotNull { byId[it.id]?.toItem(isSent = false) }.also { cached = it }
        }
        override suspend fun count() = items().size
        override suspend fun load(offset: Int, limit: Int) = items().drop(offset).take(limit)
        override suspend fun indexOf(ref: MediaRef) = items().indexOfFirst { it.ref == ref }.takeIf { it >= 0 }
    }

    private fun trashListing(): Listing = object : Listing {
        override suspend fun count() = dao.trashedCount()
        override suspend fun load(offset: Int, limit: Int) = dao.trashed(limit, offset).map { it.toItem(false) }
        override suspend fun indexOf(ref: MediaRef): Int? {
            var offset = 0
            while (true) {
                val page = dao.trashed(500, offset)
                val i = page.indexOfFirst { it.id == ref.id }
                if (i >= 0) return offset + i
                if (page.size < 500) return null
                offset += 500
            }
        }
    }

    private suspend fun searchRefs(ctx: ViewerContext.Search): List<MediaRef> {
        val result = search.get().search(ctx.query).first { it.phase == SearchPhase.COMPLETE }
        return result.groups.flatMap { g -> g.hits.map { it.item.ref } } + result.others.map { it.item.ref }
    }

    /** 연 문맥 하나의 목록과 시작 위치. 검색 문맥은 결과 순서를 [searchRefs] 로 고정한다. */
    private class Opened(val listing: Listing, val start: Int, val searchRefs: List<MediaRef>?)

    /**
     * 뷰어를 열면 화면이 [startIndex] 와 [pagerSource] 를 거의 동시에 부른다. 목록(정해진 목록의 행 읽기, 검색)은
     * 한 번만 만들어 시작 위치와 첫 페이지가 같이 쓴다. 이후 무효화는 새 목록을 만든다.
     */
    private val opening = RecentOnce<ViewerContext, Opened>(OPEN_REUSE_MS) { clock.nowMs() }

    private suspend fun open(ctx: ViewerContext): Opened = withContext(Dispatchers.IO) {
        opening.get(ctx) {
            val fixedSearch = (ctx as? ViewerContext.Search)?.let { searchRefs(it) }
            val listing = listingOf(ctx, fixedSearch)
            Opened(listing, ctx.start?.let { listing.indexOf(it) } ?: 0, fixedSearch)
        }
    }

    override fun pagerSource(context: ViewerContext): Flow<PagingData<MediaItem>> = flow {
        var current: PagingSource<Int, MediaItem>? = null
        // 검색 문맥은 열 때 한 번만 검색한다. 이후 무효화(지움 등)는 이 목록에서 빠진 것만 걸러 낸다.
        val opened = open(context)
        var first: Listing? = opened.listing
        val pager = Pager(PagingConfig(pageSize = 30, initialLoadSize = 30, enablePlaceholders = true, prefetchDistance = 5), initialKey = opened.start) {
            ListingSource { first?.also { first = null } ?: listingOf(context, opened.searchRefs) }.also { current = it }
        }
        val changes = when (context) {
            is ViewerContext.Timeline -> db.filterChanges(context.filter, { scopes.of(context.filter.album) }, emitInitialState = false)
            else -> db.invalidationTracker.createFlow("media", emitInitialState = false).throttleLatest(CHANGE_THROTTLE_MS)
        }
        coroutineScope {
            launch { changes.collect { current?.invalidate() } }
            emitAll(pager.flow)
        }
    }

    override fun item(context: ViewerContext, ref: MediaRef): Flow<MediaItem?> =
        db.invalidationTracker.createFlow("media", "sent_record", emitInitialState = true).map {
            val m = dao.byId(ref.id)?.takeIf { it.volumePresent } ?: return@map null
            val inList = if (context is ViewerContext.Trash) m.isTrashed else !m.isTrashed
            if (!inList) null
            else m.toItem(isSent = dao.countOf(rawQuery("SELECT COUNT(*) FROM sent_record WHERE media_id = ?", listOf(m.id))) > 0)
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun startIndex(context: ViewerContext): Int = if (context.start == null) 0 else open(context).start

    private class ListingSource(private val make: suspend () -> Listing) : PagingSource<Int, MediaItem>() {
        private var listing: Listing? = null
        override val jumpingSupported get() = true

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
            val l = listing ?: make().also { listing = it }
            val total = l.count()
            val key = (params.key ?: 0).coerceIn(0, maxOf(0, total - 1))
            val start = when (params) {
                is LoadParams.Refresh -> (key - params.loadSize / 2).coerceAtLeast(0)
                is LoadParams.Append -> key
                is LoadParams.Prepend -> maxOf(0, key - params.loadSize)
            }
            val size = if (params is LoadParams.Prepend) key - start else params.loadSize
            val items = l.load(start, size)
            val end = start + items.size
            return LoadResult.Page(items, start.takeIf { it > 0 }, end.takeIf { it < total }, start, maxOf(0, total - end))
        }

        override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? = state.anchorPosition
    }

    /**
     * 외부 앱이 연 uri(L-13). MediaStore 사진이면 같은 폴더 타임라인, 아니면 Foreign.
     * MediaStore 문서 uri 가 아니면(카톡 provider 등) `_id`·버킷을 조회해 보고, 안 되면 그 한 장만.
     */
    override suspend fun resolveExternal(uri: String, mime: String?): ViewerContext = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        val id = mediaStoreId(parsed) ?: return@withContext ViewerContext.Foreign(uri, mime)
        var row = dao.byId(id)
        if (row == null) {
            syncer.sync(whileVisible = true)
            row = dao.byId(id)
        }
        if (row == null || row.isTrashed || !row.volumePresent) return@withContext ViewerContext.Foreign(uri, mime)
        val ref = MediaRef(row.id, if (row.mediaType == 3) MediaKind.VIDEO else MediaKind.IMAGE)
        val filter = row.bucketId?.let { MediaFilter(MediaSurface.ALBUM, album = AlbumId.Folder(it)) } ?: MediaFilter(MediaSurface.LIBRARY)
        ViewerContext.Timeline(filter, ref)
    }

    private fun mediaStoreId(uri: Uri): Long? {
        if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return null
        return runCatching { ContentUris.parseId(uri) }.getOrNull()?.takeIf { it > 0 }
    }

    override suspend fun textBlocks(ref: MediaRef): OcrBlocks? = null

    override suspend fun motionVideo(ref: MediaRef): MotionVideo? = withContext(Dispatchers.IO) {
        if (ref.kind != MediaKind.IMAGE) return@withContext null
        val m = dao.byId(ref.id) ?: return@withContext null
        if (m.motionKind == null) {
            // 동기화 뒤 배치가 아직 못 본 사진: 지금 판별해 남긴다(파일 앞·끝 몇 KB).
            val r = runCatching { motionPhotos.probe(MediaStoreScanner.contentUri(ref.id, MediaTypes.IMAGE)) }.getOrNull()
            dao.setMotion(ref.id, r?.kind ?: MotionCodes.NONE, r?.offset, r?.length)
            return@withContext r?.let { MotionVideo(it.offset, it.length) }
        }
        val offset = m.motionOffset
        val length = m.motionLength
        if (m.motionKind == MotionCodes.NONE || offset == null || length == null || length <= 0) null else MotionVideo(offset, length)
    }

    override fun memo(ref: MediaRef): Flow<String?> = flags.observeMemo(ref.id).distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun setMemo(ref: MediaRef, text: String?): ActionResult = withContext(Dispatchers.IO) {
        val value = text?.trim()?.takeIf { it.isNotEmpty() }
        if (value != null && value.length > MEMO_MAX) return@withContext ActionResult.Failed(FailReason.INVALID_INPUT)
        val media = dao.byId(ref.id) ?: return@withContext ActionResult.Failed(FailReason.NOT_FOUND)
        db.write {
            val old = flags.get(ref.id) ?: MediaFlagEntity(ref.id, media.mediaSig)
            flags.put(listOf(old.copy(memo = value, memoUpdatedAt = clock.nowMs(), mediaSig = media.mediaSig)))
            flags.deleteEmpty()
        }
        ActionResult.Done
    }

    override fun sentRecords(ref: MediaRef): Flow<List<SentRecord>> = sent.observeFor(ref.id).map { list ->
        list.map { SentRecord(it.id, ref, it.targetPackage, it.targetLabel, it.sentAt) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun deleteSentRecord(id: Long) = withContext(Dispatchers.IO) { sent.delete(id) }

    private companion object {
        const val MEMO_MAX = 200
        /** 시작 위치와 첫 페이지가 같은 목록을 쓰는 시간. 그 뒤 다시 열면 새로 만든다. */
        const val OPEN_REUSE_MS = 3_000L
    }
}

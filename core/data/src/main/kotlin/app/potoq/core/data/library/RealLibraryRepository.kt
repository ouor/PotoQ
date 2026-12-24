package app.potoq.core.data.library

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.media.FolderRow
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.rawQuery
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.FolderAlbum
import app.potoq.core.model.MediaDetails
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** 라이브러리 보기에 영향을 주는 테이블이 바뀔 때마다(처음 포함) 방출. */
internal fun PotoqDatabase.libraryChanges(): Flow<Unit> =
    invalidationTracker.createFlow(*PotoqDatabase.LIBRARY_TABLES, emitInitialState = true).map { }

/**
 * 타임라인 Paging: Pager 하나 + DB 가 바뀌면 현재 소스 무효화(앵커 = 화면 중앙 인덱스로 위치 유지).
 * 사진 탭·앨범 상세가 같이 쓴다.
 */
internal fun timelinePager(
    db: PotoqDatabase,
    queries: TimelineQueries,
    filter: MediaFilter,
    scope: suspend () -> AlbumScope?,
): Flow<PagingData<TimelineRow>> = flow {
    var current: TimelinePagingSource? = null
    val pager = Pager(TIMELINE_PAGING, initialKey = 0) { TimelinePagingSource(queries, filter, scope).also { current = it } }
    coroutineScope {
        launch {
            db.invalidationTracker.createFlow(*PotoqDatabase.LIBRARY_TABLES, emitInitialState = false).collect { current?.invalidate() }
        }
        emitAll(pager.flow)
    }
}

/** ARCHITECTURE 2.9 r2 값. */
internal val TIMELINE_PAGING = PagingConfig(pageSize = 300, enablePlaceholders = true, initialLoadSize = 300, jumpThreshold = 900, maxSize = 3000)

@Singleton
class RealLibraryRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val dao: MediaDao,
    private val scopes: AlbumScopes,
    private val syncer: MediaSyncer,
    private val access: MediaAccess,
) : LibraryRepository {

    private val queries = TimelineQueries(dao)

    override fun layout(filter: MediaFilter): Flow<TimelineLayout> =
        db.libraryChanges().map { queries.layout(filter, scopes.of(filter.album)) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun timeline(filter: MediaFilter): Flow<PagingData<TimelineRow>> =
        timelinePager(db, queries, filter) { scopes.of(filter.album) }

    override suspend fun indexOf(filter: MediaFilter, ref: MediaRef): Int? = withContext(Dispatchers.IO) {
        val scope = scopes.of(filter.album)
        queries.indexOf(queries.layout(filter, scope), filter, scope, ref)
    }

    override fun item(ref: MediaRef): Flow<MediaItem?> =
        db.invalidationTracker.createFlow("media", "sent_record", emitInitialState = true).map {
            dao.byId(ref.id)?.takeIf { it.volumePresent && !it.isTrashed }?.let { it.toItem(isSent = isSent(it.id)) }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private suspend fun isSent(id: Long): Boolean =
        dao.countOf(rawQuery("SELECT COUNT(*) FROM sent_record WHERE media_id = ?", listOf(id))) > 0

    override suspend fun details(ref: MediaRef): MediaDetails? = withContext(Dispatchers.IO) {
        val m = dao.byId(ref.id)?.takeIf { it.volumePresent && !it.isTrashed } ?: return@withContext null
        MediaDetails(
            item = m.toItem(isSent(m.id)),
            displayName = m.displayName.orEmpty(),
            folderName = m.bucketName.orEmpty(),
            relativePath = m.relativePath.orEmpty(),
            dateModified = (m.dateModified ?: 0) * 1000,
            hasLocation = m.latE7 != null && m.lonE7 != null,
            screenshotApp = m.screenshotApp,
        )
    }

    override fun folders(): Flow<List<FolderAlbum>> =
        db.invalidationTracker.createFlow("media", "folder_attr", emitInitialState = true).map {
            dao.folders(rawQuery(FOLDERS_SQL, emptyList())).map(FolderRow::toFolder)
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun refsInDay(filter: MediaFilter, dayKey: Int): List<MediaRef> = withContext(Dispatchers.IO) {
        queries.refsInDay(filter, scopes.of(filter.album), dayKey)
    }

    override suspend fun totalBytes(refs: Collection<MediaRef>): Long = withContext(Dispatchers.IO) {
        refs.mapTo(LinkedHashSet()) { it.id }.chunked(900).sumOf { mediaDao.sizeOf(it).bytes }
    }

    override fun accessLevel(): Flow<AccessLevel> = access.levelFlow

    override suspend fun refresh() {
        access.refresh()
        syncer.sync(whileVisible = true)
    }

    private companion object {
        /** 폴더별 개수·대표(가장 최근) 사진. 폴더 앨범은 보관 사진도 센다(앨범 안에서는 보인다, L-16). */
        val FOLDERS_SQL = """
            SELECT m.bucket_id AS bucket_id, m.bucket_name AS bucket_name, m.relative_path AS relative_path, COUNT(*) AS count,
                   (SELECT c.id FROM media c WHERE c.bucket_id = m.bucket_id AND c.volume_present = 1 AND c.is_trashed = 0 ORDER BY c.sort_key DESC, c.id DESC LIMIT 1) AS cover_id,
                   (SELECT c.media_type FROM media c WHERE c.bucket_id = m.bucket_id AND c.volume_present = 1 AND c.is_trashed = 0 ORDER BY c.sort_key DESC, c.id DESC LIMIT 1) AS cover_type,
                   MAX(m.sort_key) AS latest,
                   COALESCE((SELECT fa.is_protected FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id), 0) AS is_protected,
                   COALESCE((SELECT fa.is_archived FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id), 0) AS is_archived
            FROM media m WHERE m.volume_present = 1 AND m.is_trashed = 0 AND m.bucket_id IS NOT NULL
            GROUP BY m.bucket_id ORDER BY latest DESC
        """.trimIndent()
    }
}

private fun FolderRow.toFolder() = FolderAlbum(
    bucketId = bucketId,
    name = bucketName.orEmpty(),
    relativePath = relativePath.orEmpty(),
    count = count,
    cover = refOf(coverId, coverType),
    latestTakenAt = latest,
    isProtected = isProtected,
    isArchived = isArchived,
)

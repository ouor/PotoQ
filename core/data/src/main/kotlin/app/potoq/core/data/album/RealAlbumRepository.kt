package app.potoq.core.data.album

import androidx.paging.PagingData
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.AlbumScopes
import app.potoq.core.data.library.TimelineQueries
import app.potoq.core.data.library.filterChanges
import app.potoq.core.data.library.libraryChanges
import app.potoq.core.data.library.refOf
import app.potoq.core.data.library.timelinePager
import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumExclusionEntity
import app.potoq.core.database.user.AlbumItemEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.user.CategoryOverrideEntity
import app.potoq.core.database.user.FolderAttrEntity
import app.potoq.core.database.write
import app.potoq.core.database.index.PlaceDao
import app.potoq.core.database.index.PlaceStates
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumOverview
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.AppChip
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.model.TrashSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 앨범(SC-07, SC-08). 앨범은 앱 안에만 있고 사진 파일을 옮기거나 복사하지 않는다(A-02).
 * - 내 앨범·자동(SMART)·장소(PLACE): `album_item` 물질화. 자동 항목은 [AutoAlbumWriter] 로 분석 쪽이 갱신한다.
 * - 분류(CATEGORY): 분석 결과 + 사용자 수정 조건(물질화하지 않음).
 * - 앨범 안 그리드는 보관 사진도 보인다(L-16).
 */
@Singleton
class RealAlbumRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val mediaDao: MediaDao,
    private val albums: AlbumDao,
    private val scopes: AlbumScopes,
    private val clock: Clock,
    private val places: PlaceDao,
) : AlbumRepository {

    private val queries = TimelineQueries(mediaDao)

    /** 앨범 안 목록: 앨범 화면이 넘긴 조건 칩 + 이 앨범 + [MediaSurface.ALBUM]. */
    private fun inAlbum(id: AlbumId, filter: MediaFilter) = filter.copy(album = id, surface = MediaSurface.ALBUM)

    private suspend fun summary(id: AlbumId): AlbumSummary? {
        val scope = scopes.of(id)
        if (scope == AlbumScope.Nothing) return null
        val filter = MediaFilter(MediaSurface.ALBUM, album = id)
        val count = queries.count(filter, scope)
        val cover = if (count > 0) queries.page(filter, scope, 0, 1).firstOrNull()?.let { refOf(it.id, it.mediaType) } else null
        return when (id) {
            is AlbumId.Basic -> AlbumSummary(id, AlbumType.BASIC, null, count, cover, basic = id.kind)
            is AlbumId.Folder -> {
                if (count == 0) return null
                val attr = albums.folderAttr(id.bucketId)
                AlbumSummary(id, AlbumType.FOLDER, folderName(id.bucketId), count, cover, attr?.isProtected == true, attr?.isArchived == true)
            }
            is AlbumId.Stored -> {
                val a = albums.byId(id.id) ?: return null
                val category = if (a.type == AlbumTypes.CATEGORY) categoryOf(a) else null
                AlbumSummary(id, typeOf(a.type), a.name.takeIf { category == null }, count, cover, a.isProtected, a.isArchived, category = category)
            }
        }
    }

    private suspend fun folderName(bucketId: Long): String =
        mediaDao.ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE m.bucket_id = ? LIMIT 1", listOf(bucketId)))
            .firstOrNull()?.let { mediaDao.byId(it.id)?.bucketName }.orEmpty()

    // place_cluster 는 분석 배치마다 바뀌므로 LIBRARY_TABLES 에 넣지 않고(타임라인 무효화 방지) 여기서만 함께 본다.
    override fun albums(): Flow<AlbumOverview> = combine(db.libraryChanges(), places.observeClusters()) { _, _ -> }.map {
        suspend fun stored(type: Int) = albums.byType(type).sortedWith(compareBy({ it.sortOrder ?: 0 }, { -it.createdAt }))
            .mapNotNull { summary(AlbumId.Stored(it.id)) }
        val folderIds = mediaDao.ids(
            rawQuery(
                "SELECT m.bucket_id AS id, 0 AS media_type FROM media m WHERE ${MediaFilterSql.VISIBLE} AND m.bucket_id IS NOT NULL " +
                    "GROUP BY m.bucket_id ORDER BY MAX(m.sort_key) DESC",
                emptyList(),
            ),
        )
        AlbumOverview(
            basics = listOf(BasicAlbum.FAVORITES, BasicAlbum.VIDEOS, BasicAlbum.RECENT).mapNotNull { summary(AlbumId.Basic(it)) },
            categories = stored(AlbumTypes.CATEGORY),
            places = stored(AlbumTypes.PLACE),
            placeSuggestionCount = placeSuggestionCount(),
            userAlbums = stored(AlbumTypes.USER),
            smartAlbums = stored(AlbumTypes.SMART),
            folders = folderIds.mapNotNull { summary(AlbumId.Folder(it.id)) },
            archive = summary(AlbumId.Basic(BasicAlbum.ARCHIVE))!!,
            trash = mediaDao.trashSummary().let { TrashSummary(it.count, it.bytes) },
        )
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** [제안 N] 숫자. 묶음의 저장된 사진 수로 센다(제안 화면은 [RealPlaceRepository] 가 다시 센다). */
    private suspend fun placeSuggestionCount(): Int {
        val fresh = places.clusters().filter { it.state == PlaceStates.NEW }
        if (fresh.isEmpty()) return 0
        val total = mediaDao.countOf(rawQuery("SELECT COUNT(*) FROM media m WHERE ${MediaFilterSql.VISIBLE}", emptyList()))
        val min = PlaceRules.minCount(total)
        return fresh.count { it.count >= min }
    }

    override fun album(id: AlbumId): Flow<AlbumSummary?> =
        db.libraryChanges().map { summary(id) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun layout(id: AlbumId, filter: MediaFilter): Flow<TimelineLayout> {
        val f = inAlbum(id, filter)
        return db.filterChanges(f, { scopes.of(id) }).map { queries.layout(f, scopes.of(id)) }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    override fun items(id: AlbumId, filter: MediaFilter): Flow<PagingData<TimelineRow>> =
        timelinePager(db, queries, inAlbum(id, filter)) { scopes.of(id) }

    override suspend fun refs(id: AlbumId, filter: MediaFilter): List<MediaRef> = withContext(Dispatchers.IO) {
        queries.refs(inAlbum(id, filter), scopes.of(id))
    }

    override fun appChips(id: AlbumId): Flow<List<AppChip>> = db.libraryChanges().map {
        val w = MediaFilterSql.where(MediaFilter(MediaSurface.ALBUM, album = id), scopes.of(id))
        mediaDao.appCounts(
            rawQuery(
                "SELECT m.screenshot_app AS app, COUNT(*) AS count FROM media m WHERE ${w.clause} AND m.screenshot_app IS NOT NULL " +
                    "GROUP BY m.screenshot_app ORDER BY count DESC",
                w.args,
            ),
        ).map { AppChip(it.app, it.count) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun create(name: String, initial: List<MediaRef>): Long {
        require(name.isNotBlank()) { "blank album name" }
        return withContext(Dispatchers.IO) {
            val now = clock.nowMs()
            db.write {
                val id = albums.insert(AlbumEntity(type = AlbumTypes.USER, name = name.trim(), createdAt = now, updatedAt = now))
                insertItems(id, initial, AlbumOrigins.USER)
                id
            }
        }
    }

    override suspend fun rename(albumId: Long, name: String) {
        require(name.isNotBlank()) { "blank album name" }
        withContext(Dispatchers.IO) { albums.rename(albumId, name.trim(), clock.nowMs()) }
    }

    override suspend fun delete(albumId: Long) = withContext(Dispatchers.IO) {
        val a = albums.byId(albumId) ?: return@withContext
        require(a.type != AlbumTypes.CATEGORY) { "category albums are fixed" }
        albums.delete(albumId)
        // 장소 앨범을 지우면 그 묶음을 다시 제안할 수 있게 한다.
        if (a.type == AlbumTypes.PLACE) places.albumDeleted(albumId)
    }

    private suspend fun sigsOf(ids: Collection<Long>): Map<Long, String> =
        ids.chunked(900).flatMap { mediaDao.byIds(it) }.associate { it.id to it.mediaSig }

    private suspend fun insertItems(albumId: Long, refs: Collection<MediaRef>, origin: Int) {
        if (refs.isEmpty()) return
        val sigs = sigsOf(refs.map { it.id })
        val now = clock.nowMs()
        albums.insertItems(refs.filter { it.id in sigs }.map { AlbumItemEntity(albumId, it.id, sigs[it.id], now, origin) })
    }

    override suspend fun add(albumId: Long, refs: Collection<MediaRef>) = withContext(Dispatchers.IO) {
        val a = albums.byId(albumId) ?: return@withContext
        if (a.type == AlbumTypes.CATEGORY) {
            categoryOf(a)?.let { putOverrides(it, refs, included = true) }
            return@withContext
        }
        db.write {
            insertItems(albumId, refs, AlbumOrigins.USER)
            albums.deleteExclusions(albumId, refs.map { it.id })
        }
    }

    override suspend fun remove(albumId: Long, refs: Collection<MediaRef>) = withContext(Dispatchers.IO) {
        val a = albums.byId(albumId) ?: return@withContext
        if (a.type == AlbumTypes.CATEGORY) {
            categoryOf(a)?.let { putOverrides(it, refs, included = false) }
            return@withContext
        }
        val ids = refs.map { it.id }
        db.write {
            albums.deleteItems(albumId, ids)
            if (a.type != AlbumTypes.USER) {
                val sigs = sigsOf(ids)
                albums.insertExclusions(ids.map { AlbumExclusionEntity(albumId, it, sigs[it]) })
            }
        }
    }

    override suspend fun setProtected(id: AlbumId, on: Boolean) = withContext(Dispatchers.IO) {
        when (id) {
            is AlbumId.Stored -> albums.setProtected(id.id, on, clock.nowMs())
            is AlbumId.Folder -> albums.putFolderAttr((albums.folderAttr(id.bucketId) ?: FolderAttrEntity(id.bucketId)).copy(isProtected = on))
            is AlbumId.Basic -> Unit
        }
    }

    override suspend fun setArchived(id: AlbumId, on: Boolean) = withContext(Dispatchers.IO) {
        when (id) {
            is AlbumId.Stored -> albums.setArchived(id.id, on, clock.nowMs())
            is AlbumId.Folder -> albums.putFolderAttr((albums.folderAttr(id.bucketId) ?: FolderAttrEntity(id.bucketId)).copy(isArchived = on))
            is AlbumId.Basic -> Unit
        }
    }

    override suspend fun excludeFromCategory(category: Category, refs: Collection<MediaRef>) =
        withContext(Dispatchers.IO) { putOverrides(category, refs, included = false) }

    override suspend fun includeInCategory(category: Category, refs: Collection<MediaRef>) =
        withContext(Dispatchers.IO) { putOverrides(category, refs, included = true) }

    private suspend fun putOverrides(category: Category, refs: Collection<MediaRef>, included: Boolean) {
        val sigs = sigsOf(refs.map { it.id })
        albums.putOverrides(refs.map { CategoryOverrideEntity(it.id, CategoryCodes.of(category), included, sigs[it.id]) })
    }

    /** 비슷한 사진 후보는 코어 A(벡터 검색). 실제 구현이 생기기 전까지 빈 목록. */
    override fun fillSuggestions(albumId: Long): Flow<List<MediaItem>> = flowOf(emptyList())

    override suspend fun smartQuery(albumId: Long): SearchQuery? = withContext(Dispatchers.IO) {
        albums.byId(albumId)?.takeIf { it.type == AlbumTypes.SMART }?.queryJson?.let { runCatching { SearchQuery.decode(it) }.getOrNull() }
    }

    override suspend fun updateSmartQuery(albumId: Long, query: SearchQuery) = withContext(Dispatchers.IO) {
        val a = albums.byId(albumId) ?: return@withContext
        require(a.type == AlbumTypes.SMART) { "not a smart album" }
        albums.setQuery(albumId, query.encode(), clock.nowMs())
    }

    private fun categoryOf(a: AlbumEntity): Category? = a.queryJson?.toIntOrNull()?.let(CategoryCodes::toCategory)

    private fun typeOf(code: Int) = when (code) {
        AlbumTypes.SMART -> AlbumType.SMART
        AlbumTypes.PLACE -> AlbumType.PLACE
        AlbumTypes.CATEGORY -> AlbumType.CATEGORY
        else -> AlbumType.USER
    }
}


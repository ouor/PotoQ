package app.potoq.core.data.library

import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.exif.ExifReader
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.media.FolderRow
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.SqlWhere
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform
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

/** 라이브러리 보기에 영향을 주는 테이블이 바뀔 때마다(처음 포함) 방출. 연속 변화는 [CHANGE_THROTTLE_MS] 마다 한 번. */
internal fun PotoqDatabase.libraryChanges(): Flow<Unit> =
    invalidationTracker.createFlow(*PotoqDatabase.LIBRARY_TABLES, emitInitialState = true).map { }.throttleLatest(CHANGE_THROTTLE_MS)

/**
 * 이 조건의 목록이 읽는 테이블([SqlWhere.tables] + 행 열 + 앨범 범위)이 바뀔 때만 방출. 기본 사진 탭은 분석 결과
 * (`media_features`)를 읽지 않으므로 색인 중에도 다시 읽지 않는다.
 */
internal fun PotoqDatabase.filterChanges(
    filter: MediaFilter,
    scope: suspend () -> AlbumScope?,
    emitInitialState: Boolean = true,
): Flow<Unit> = flow {
    val tables = MediaFilterSql.where(filter, scope()).tables + MediaFilterSql.ROW_TABLES +
        (if (filter.album != null) setOf("album", "album_item") else emptySet())
    emitAll(invalidationTracker.createFlow(*tables.toTypedArray(), emitInitialState = emitInitialState).map { })
}.throttleLatest(CHANGE_THROTTLE_MS)

/** 앞 값은 바로, 그다음은 [periodMs] 마다 마지막 값 하나(분석이 사진마다 커밋해도 화면은 초당 두 번까지만 다시 읽는다). */
internal fun <T> Flow<T>.throttleLatest(periodMs: Long): Flow<T> = conflate().transform {
    emit(it)
    delay(periodMs)
}

internal const val CHANGE_THROTTLE_MS = 500L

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
            db.filterChanges(filter, scope, emitInitialState = false).collect { current?.invalidate() }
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
    private val exif: ExifReader,
) : LibraryRepository {

    private val queries = TimelineQueries(dao)

    override fun layout(filter: MediaFilter): Flow<TimelineLayout> =
        db.filterChanges(filter, { scopes.of(filter.album) }).map { queries.layout(filter, scopes.of(filter.album)) }
            .distinctUntilChanged().flowOn(Dispatchers.IO)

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
        val e = if (m.mediaType == MediaTypes.IMAGE) exif.read(MediaStoreScanner.contentUri(m.id, MediaTypes.IMAGE)) else null
        MediaDetails(
            item = m.toItem(isSent(m.id)),
            displayName = m.displayName.orEmpty(),
            folderName = m.bucketName.orEmpty(),
            relativePath = m.relativePath.orEmpty(),
            dateModified = (m.dateModified ?: 0) * 1000,
            hasLocation = m.latE7 != null && m.lonE7 != null,
            screenshotApp = m.screenshotApp,
            cameraMake = e?.cameraMake,
            cameraModel = e?.cameraModel,
            lensModel = e?.lensModel,
            focalLengthMm = e?.focalLengthMm,
            focalLength35mm = e?.focalLength35mm,
            fNumber = e?.fNumber,
            exposureTimeS = e?.exposureTimeS,
            iso = e?.iso,
            latitude = e?.latitude,
            longitude = e?.longitude,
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
        refs.mapTo(LinkedHashSet()) { it.id }.chunked(900).sumOf { dao.sizeOf(it).bytes }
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
                   COALESCE((SELECT fa.is_archived FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id), 0) AS is_archived,
                   COALESCE((SELECT fa.analysis_excluded FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id), 0) AS analysis_excluded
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
    isAnalysisExcluded = analysisExcluded,
)

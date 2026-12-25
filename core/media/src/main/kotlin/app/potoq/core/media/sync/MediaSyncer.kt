package app.potoq.core.media.sync

import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.SyncStateEntity
import app.potoq.core.database.user.RelinkDao
import app.potoq.core.database.write
import app.potoq.core.media.boundary.MediaChange
import app.potoq.core.media.boundary.MediaChangeEvents
import app.potoq.core.media.boundary.SyncPhase
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.thumb.MediaThumbnails
import app.potoq.core.model.AccessLevel
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * MediaStore → `media` 미러 동기화(ARCHITECTURE 2.6 r2, ADR-0006). 한 번에 하나만 돈다(Mutex).
 *
 * 볼륨마다 `sync_state(version, generation, zone)` 를 둔다.
 * - version·시간대가 바뀌었거나 처음이면 그 볼륨 전체(최신순 2,000행 키셋 페이지, 첫 페이지 즉시 반영).
 * - 같으면 `GENERATION_MODIFIED > generation` 행만 읽어 반영.
 * - 휴지통 사진도 읽어 `is_trashed` 로 남긴다(되살리면 분석 결과 유지). 영구 삭제는 generation 에 드러나지 않으므로
 *   매번 스캔이 끝난 뒤 `_id` 집합 차이로 찾는다(전체 동기화도 같다).
 * - 부분 접근(PARTIAL)은 선택 범위가 바뀌어도 generation 이 그대로라 매번 전체를 다시 읽는다(작은 집합).
 * - 사라진 볼륨은 행을 지우지 않고 숨긴다(`volume_present=0`).
 * 끝나면 사용자 데이터 재연결(media_sig) 후 [MediaChangeEvents.changes] 를 방출한다.
 */
@Singleton
class MediaSyncer @Inject constructor(
    private val db: PotoqDatabase,
    private val dao: MediaDao,
    private val relinkDao: RelinkDao,
    private val scanner: MediaStoreScanner,
    private val access: MediaAccess,
    private val clock: Clock,
    @ApplicationScope private val appScope: CoroutineScope,
) : MediaChangeEvents {

    private val mutex = Mutex()
    private val _changes = MutableSharedFlow<MediaChange>(extraBufferCapacity = 16)
    private val _phase = MutableStateFlow(SyncPhase.NEVER)
    private val _lastStats = MutableStateFlow<SyncStats?>(null)

    override val changes: SharedFlow<MediaChange> = _changes.asSharedFlow()
    override val phase: StateFlow<SyncPhase> = _phase.asStateFlow()

    /** 마지막 동기화 측정값(디버그 메뉴·로그용). */
    val lastStats: StateFlow<SyncStats?> = _lastStats.asStateFlow()

    /**
     * 동기화를 시작하고 "보여줄 수 있을 때"까지 기다린다: 증분이면 끝날 때까지, 첫 동기화면 첫 페이지가 들어갈 때까지
     * (나머지는 앱 범위에서 이어서 돈다). 이미 돌고 있으면 그것이 끝난 뒤 한 번 더 돈다.
     */
    suspend fun sync(whileVisible: Boolean) {
        val ready = CompletableDeferred<Unit>()
        appScope.launch(Dispatchers.IO) {
            try {
                mutex.withLock { runSync(whileVisible) { ready.complete(Unit) } }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                PotoqLog.e(MediaLog.SYNC) { "sync failed cause=${e.javaClass.simpleName}" }
            } finally {
                ready.complete(Unit)
            }
        }
        ready.await()
    }

    private suspend fun runSync(whileVisible: Boolean, onDisplayable: () -> Unit) = withContext(Dispatchers.IO) {
        val level = access.level()
        if (level == AccessLevel.NONE) {
            PotoqLog.i(MediaLog.SYNC) { "sync skipped: no photo access" }
            onDisplayable()
            return@withContext
        }
        val started = clock.nowMs()
        val zone = ZoneId.systemDefault()
        val states = dao.syncStates().associateBy { it.volumeName }
        val volumes = scanner.volumes()
        val added = ArrayList<Long>()
        val modified = ArrayList<Long>()
        val removed = ArrayList<Long>()
        var fullResync = false
        var rowsRead = 0

        // 사라진 볼륨은 숨기고, 다시 나타난 볼륨은 되살린다. 이미 숨긴 볼륨은 다시 알리지 않는다.
        for (gone in dao.volumes() - volumes) {
            val stillShown = dao.presentIdsIn(gone)
            if (stillShown.isNotEmpty()) {
                dao.setVolumePresent(gone, false)
                removed += stillShown
                PotoqLog.i(MediaLog.SYNC) { "volume $gone gone: hid ${stillShown.size}" }
            }
        }

        for (volume in volumes.sorted()) {
            val volStart = clock.nowMs()
            val a0 = added.size
            val m0 = modified.size
            val r0 = removed.size
            val read0 = rowsRead
            val back = dao.setVolumePresent(volume, true)
            if (back > 0) PotoqLog.i(MediaLog.SYNC) { "volume $volume back: shown $back" }
            val version = scanner.version(volume)
            val generation = scanner.generation(volume)
            val state = states[volume]
            val full = state == null || state.version != version || state.zoneId != zone.id || level == AccessLevel.PARTIAL
            val why = when {
                state == null -> "first"
                state.version != version -> "version"
                state.zoneId != zone.id -> "zone ${state.zoneId}->${zone.id}"
                level == AccessLevel.PARTIAL -> "partial-access"
                else -> "incremental"
            }
            val before = dao.idsIn(volume).toHashSet()
            if (full) {
                if (state == null && _phase.value == SyncPhase.NEVER) _phase.value = SyncPhase.INITIAL
                fullResync = fullResync || state != null
                var first = true
                rowsRead += scanPages(volume, sinceGeneration = null, zone) { rows ->
                    applyRows(rows, before, added, modified, removed)
                    if (first) { first = false; onDisplayable() }
                }
            } else if (generation > state.generation) {
                rowsRead += scanPages(volume, sinceGeneration = state.generation, zone) { rows ->
                    applyRows(rows, before, added, modified, removed)
                }
            }
            // 삭제는 스캔이 끝난 뒤 지금 있는 id 집합과 비교해 정한다. 페이지에서 못 본 행을 지우지 않는다(스캔 도중
            // 순서가 바뀌어도 사진을 잃지 않게). 전체·증분 모두 같은 방식.
            val present = scanner.allIds(volume).toHashSet()
            val gone = before.filterNot { it in present }
            deleteIds(gone)
            removed += gone
            dao.putSyncState(SyncStateEntity(volume, version, generation, clock.nowMs(), zone.id))
            PotoqLog.i(MediaLog.SYNC) {
                "volume $volume ${if (full) "full" else "incremental"} ($why) gen ${state?.generation ?: "-"}->$generation" +
                    " read=${rowsRead - read0} added=${added.size - a0} changed=${modified.size - m0} removed=${removed.size - r0}" +
                    " ${clock.nowMs() - volStart}ms"
            }
        }

        val relinked = relinkUserData()
        val change = MediaChange(added, modified, removed, fullResync, whileVisible)
        val stats = SyncStats(clock.nowMs() - started, rowsRead, added.size, modified.size, removed.size, relinked, dao.count())
        _lastStats.value = stats
        PotoqLog.i(MediaLog.SYNC) {
            "sync done ${stats.durationMs}ms level=$level visible=$whileVisible full=$fullResync read=${stats.rowsRead}" +
                " added=${stats.added} changed=${stats.modified} removed=${stats.removed} relinked=${stats.relinked} total=${stats.total}"
        }
        _phase.value = SyncPhase.READY
        onDisplayable()
        MediaThumbnails.invalidate(modified + removed)
        if (!change.isEmpty) _changes.emit(change)
    }

    /**
     * 한 페이지를 한 트랜잭션으로. 기존 행은 내용(date_modified·크기)이 바뀌었을 때만 modified.
     * 휴지통으로 간 행은 removed, 휴지통에서 돌아온 행은 added(분석 결과는 남아 있다).
     */
    private suspend fun applyRows(
        rows: List<MediaEntity>,
        before: Set<Long>,
        added: MutableList<Long>,
        modified: MutableList<Long>,
        removed: MutableList<Long>,
    ) {
        if (rows.isEmpty()) return
        val existing = rows.filter { it.id in before }.map { it.id }
        val stamps = existing.chunked(CHUNK).flatMap { dao.stamps(it) }.associateBy { it.id }
        // @Upsert 는 모든 열을 덮는다. MediaStore 에 없는 열(위치·움직이는 사진)은 내용이 그대로면 이전 값을 지킨다.
        // 내용(date_modified·크기)이 바뀐 사진은 null 로 두어 다시 읽게 한다.
        val merged = rows.map { row ->
            val old = stamps[row.id]
            if (old == null || old.dateModified != row.dateModified || old.sizeBytes != row.sizeBytes) row
            else row.copy(
                latE7 = row.latE7 ?: old.latE7,
                lonE7 = row.lonE7 ?: old.lonE7,
                motionKind = old.motionKind,
                motionOffset = old.motionOffset,
                motionLength = old.motionLength,
            )
        }
        db.write { dao.upsert(merged) }
        for (row in rows) {
            val old = stamps[row.id]
            when {
                row.id !in before -> if (!row.isTrashed) added += row.id
                old == null -> Unit
                !old.isTrashed && row.isTrashed -> removed += row.id
                old.isTrashed && !row.isTrashed -> added += row.id
                old.dateModified != row.dateModified || old.sizeBytes != row.sizeBytes -> modified += row.id
            }
        }
    }

    /** 키셋 페이지로 끝까지 읽어 [onPage] 에 넘긴다. 읽은 행 수. */
    private suspend fun scanPages(
        volume: String,
        sinceGeneration: Long?,
        zone: ZoneId,
        onPage: suspend (List<MediaEntity>) -> Unit,
    ): Int {
        var read = 0
        var key: ScanKeyset.Key? = null
        do {
            val page = scanner.page(volume, sinceGeneration, key, PAGE, zone)
            read += page.rows.size
            onPage(page.rows)
            key = page.next
        } while (key != null)
        return read
    }

    private suspend fun deleteIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.write { ids.chunked(CHUNK).forEach { dao.deleteIds(it) } }
    }

    /** media_id 가 사라진 사용자 데이터를 같은 서명의 새 id 로 잇는다(4.1). 이은 수. */
    private suspend fun relinkUserData(): Int {
        var count = 0
        for (orphan in relinkDao.orphans()) {
            val newId = dao.idBySig(orphan.mediaSig) ?: continue
            relinkDao.relink(orphan.mediaId, newId)
            count++
        }
        return count
    }

    /** 첫 동기화 기준을 지운다(디버그 "다시 동기화", 시험). 미러 행은 남는다. */
    suspend fun resetSyncState() = dao.clearSyncStates()

    data class SyncStats(
        val durationMs: Long,
        val rowsRead: Int,
        val added: Int,
        val modified: Int,
        val removed: Int,
        val relinked: Int,
        val total: Int,
    )

    private companion object {
        const val PAGE = 2_000
        const val CHUNK = 900
    }
}

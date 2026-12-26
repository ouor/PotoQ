package app.potoq.core.testing.fake

import androidx.paging.PagingData
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.TrashRepository
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.FailReason
import app.potoq.core.model.FolderAlbum
import app.potoq.core.model.MediaDetails
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.RawPair
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.model.FlaggedPhoto
import app.potoq.core.model.TrashSummary
import app.potoq.core.model.WarnedAlbum
import app.potoq.core.model.TrashedItem
import app.potoq.core.testing.paging.asPagingFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** 타임라인 칸 목록과 위치 표를 같은 입력으로 만든다(둘이 항상 맞게). */
internal fun FakeWorld.timelineOf(s: FakeWorld.State, filter: MediaFilter): Pair<TimelineLayout, List<TimelineRow>> {
    val items = filtered(s, filter)
    val days = ArrayList<Int>()
    val counts = ArrayList<Int>()
    val rows = ArrayList<TimelineRow>(items.size + items.size / 10)
    var i = 0
    while (i < items.size) {
        val day = items[i].item.dayKey
        var j = i
        while (j < items.size && items[j].item.dayKey == day) j++
        days += day
        counts += j - i
        rows += TimelineRow.DayHeader(day, j - i)
        for (k in i until j) rows += TimelineRow.Cell(item(s, items[k]))
        i = j
    }
    return TimelineLayout.of(days.toIntArray(), counts.toIntArray()) to rows
}

/** 플랫폼 확인 대화상자 흉내. [handle] 은 IntentSender 가 아니므로 `:core:ui` 실행 도우미는 바로 승인으로 처리한다. */
data class FakePlatformHandle(val action: String, val count: Int)

@Singleton
class FakeLibraryRepository @Inject constructor(private val world: FakeWorld) : LibraryRepository {

    override fun layout(filter: MediaFilter): Flow<TimelineLayout> =
        world.both.map { (s, _) -> world.timelineOf(s, filter).first }.distinctUntilChanged()

    override fun timeline(filter: MediaFilter): Flow<PagingData<TimelineRow>> =
        world.both.map { (s, _) -> world.timelineOf(s, filter).second }.distinctUntilChanged()
            .flatMapLatest { it.asPagingFlow() }

    override suspend fun indexOf(filter: MediaFilter, ref: MediaRef): Int? {
        val rows = world.timelineOf(world.current, filter).second
        return rows.indexOfFirst { it is TimelineRow.Cell && it.item.ref == ref }.takeIf { it >= 0 }
    }

    override fun item(ref: MediaRef): Flow<MediaItem?> = world.both.map { (s, _) ->
        s.byId[ref.id]?.takeIf { it.id !in s.trashed && world.accessible(s, it) }?.let { world.item(s, it) }
    }.distinctUntilChanged()

    override suspend fun details(ref: MediaRef): MediaDetails? {
        world.latency()
        val s = world.current
        val m = s.byId[ref.id]?.takeIf { world.accessible(s, it) } ?: return null
        val base = MediaDetails(world.item(s, m), m.displayName, m.bucketName, m.relativePath, m.item.takenAt, m.hasLocation, m.screenshotApp)
        // 촬영 정보(S2-50): 카메라 사진만. 값은 id 로 정해 화면이 매번 같게.
        if (m.item.kind != MediaKind.IMAGE || m.screenshotApp != null) return base
        val n = (m.id % 4).toInt()
        return base.copy(
            cameraMake = "samsung", cameraModel = "Galaxy S23 Ultra",
            lensModel = if (n == 3) null else "Galaxy S23 Ultra back camera",
            focalLengthMm = floatArrayOf(6.3f, 2.2f, 10.0f, 6.3f)[n], focalLength35mm = intArrayOf(23, 13, 69, 23)[n],
            fNumber = floatArrayOf(1.7f, 2.2f, 2.4f, 1.7f)[n], exposureTimeS = doubleArrayOf(1 / 120.0, 1 / 60.0, 1 / 250.0, 0.5)[n],
            iso = intArrayOf(50, 200, 100, 1600)[n],
            latitude = if (m.hasLocation) 37.5665 + (m.id % 100) / 10_000.0 else null,
            longitude = if (m.hasLocation) 126.9780 + (m.id % 100) / 10_000.0 else null,
        )
    }

    override fun folders(): Flow<List<FolderAlbum>> = world.both.map { (s, _) ->
        s.visible.filter { world.accessible(s, it) }.groupBy { it.bucketId }.map { (bucket, list) ->
            FolderAlbum(bucket, list.first().bucketName, list.first().relativePath, list.size, list.first().item.ref,
                list.first().item.takenAt, bucket in s.protectedFolders, bucket in s.archivedFolders, bucket in s.analysisExcludedFolders)
        }.sortedByDescending { it.latestTakenAt }
    }.distinctUntilChanged()

    override suspend fun refsInDay(filter: MediaFilter, dayKey: Int): List<MediaRef> =
        world.filtered(world.current, filter).filter { it.item.dayKey == dayKey }.map { it.item.ref }

    override suspend fun totalBytes(refs: Collection<MediaRef>): Long {
        val ids = refs.mapTo(HashSet()) { it.id }
        return world.current.media.filter { it.item.ref.id in ids }.sumOf { it.item.sizeBytes.coerceAtLeast(0) }
    }

    override fun accessLevel(): Flow<AccessLevel> = world.scenarios.scenario.map { it.access.toLevel() }.distinctUntilChanged()

    override suspend fun refresh() = world.latency()
}

internal fun AccessScenario.toLevel() = when (this) {
    AccessScenario.NONE -> AccessLevel.NONE
    AccessScenario.PARTIAL -> AccessLevel.PARTIAL
    AccessScenario.FULL -> AccessLevel.FULL
}

@Singleton
class FakeMediaActions @Inject constructor(private val world: FakeWorld) : MediaActions {
    private val tokens = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, () -> Unit>()

    /** 시나리오에 따라 바로 적용하거나 확인을 요구한다. */
    private suspend fun perform(action: String, count: Int, needsSystem: Boolean, apply: () -> Unit): ActionResult {
        world.latency()
        val scenario = world.scenarios.current
        if (scenario.failWrites) return ActionResult.Failed(FailReason.IO_ERROR)
        if (needsSystem && scenario.requireSystemConfirmation) {
            val token = tokens.getAndIncrement()
            pending[token] = apply
            return ActionResult.NeedsUserConfirmation(PlatformRequest(FakePlatformHandle(action, count)), token)
        }
        apply()
        return ActionResult.Done
    }

    private fun ids(refs: Collection<MediaRef>) = refs.map { it.id }.toSet()

    override suspend fun trash(refs: Collection<MediaRef>) = perform("trash", refs.size, true) {
        val now = world.nowMs()
        world.update { s -> s.copy(trashed = s.trashed + ids(refs).associateWith { now }) }
    }

    override suspend fun restore(refs: Collection<MediaRef>) = perform("restore", refs.size, true) {
        world.update { s -> s.copy(trashed = s.trashed - ids(refs)) }
    }

    override suspend fun deleteForever(refs: Collection<MediaRef>) = perform("delete", refs.size, true) {
        val gone = ids(refs)
        world.update { s -> s.copy(media = s.media.filterNot { it.id in gone }, trashed = s.trashed - gone, basket = s.basket - gone) }
    }

    override suspend fun setFavorite(refs: Collection<MediaRef>, favorite: Boolean) = perform("favorite", refs.size, true) {
        val target = ids(refs)
        world.update { s ->
            s.copy(media = s.media.map { if (it.id in target) it.copy(item = it.item.copy(isFavorite = favorite)) else it })
        }
    }

    override suspend fun setArchived(refs: Collection<MediaRef>, archived: Boolean) = perform("archive", refs.size, false) {
        world.update { s -> s.copy(archived = if (archived) s.archived + ids(refs) else s.archived - ids(refs)) }
    }

    override suspend fun complete(token: Long, granted: Boolean): ActionResult {
        val apply = pending.remove(token) ?: return ActionResult.Failed(FailReason.INVALID_INPUT)
        if (!granted) return ActionResult.Failed(FailReason.USER_CANCELLED)
        apply()
        return ActionResult.Done
    }

    override suspend fun deletionWarnings(refs: Collection<MediaRef>): DeletionWarnings {
        val s = world.current
        val list = refs.distinctBy { it.id }.mapNotNull { s.byId[it.id] }
        val userAlbums = s.albums.values.filter { it.type == AlbumType.USER }
        val fav = list.filter { it.item.isFavorite }
        val inUser = list.filter { m -> userAlbums.any { m.id in it.members } }
        val prot = list.filter { world.isProtected(s, it) }
        val protAlbums = s.albums.values.filter { a -> a.isProtected && prot.any { it.id in world.albumMembers(s, a) } }
            .map { AlbumId.Stored(it.id) }
        val flaggedMedia = list.filter { it in fav || it in inUser || it in prot }
        val photos = flaggedMedia.map { m ->
            val albums = s.albums.values.filter { a -> (a.type == AlbumType.USER || a.isProtected) && m.id in world.albumMembers(s, a) }
                .sortedWith(compareBy({ it.type != AlbumType.USER }, { it.name.orEmpty() }))
                .map { WarnedAlbum(AlbumId.Stored(it.id), it.name.orEmpty(), it.isProtected) } +
                listOfNotNull(if (m.bucketId in s.protectedFolders) WarnedAlbum(AlbumId.Folder(m.bucketId), m.bucketName, true) else null)
            FlaggedPhoto(m.item.ref, m.item.isFavorite, world.isProtected(s, m), albums)
        }
        return DeletionWarnings(list.size, fav.size, inUser.size, prot.size, protAlbums, flaggedMedia.map { it.item.ref }.toSet(), photos, rawPairs(s, list))
    }

    /** 실제와 같은 규칙(2B-18): 같은 폴더, 확장자 뺀 같은 이름, 촬영 1초 안, RAW 하나 + JPEG·HEIC 하나. 후보가 둘 이상이면 짝 없음. */
    private fun rawPairs(s: FakeWorld.State, list: List<FakeMedia>): List<RawPair> {
        val raw = setOf("dng", "arw", "cr2", "cr3", "nef", "nrw", "orf", "rw2", "raf", "pef", "srw")
        val plain = setOf("jpg", "jpeg", "heic", "heif")
        fun ext(m: FakeMedia) = m.displayName.substringAfterLast('.', "").lowercase()
        fun base(m: FakeMedia) = m.displayName.substringBeforeLast('.', "").lowercase()
        fun pair(a: FakeMedia, b: FakeMedia) = a.id != b.id && a.bucketId == b.bucketId && base(a).isNotEmpty() && base(a) == base(b) &&
            kotlin.math.abs(a.item.takenAt - b.item.takenAt) <= 999 &&
            ((ext(a) in raw && ext(b) in plain) || (ext(b) in raw && ext(a) in plain))
        val chosen = list.mapTo(HashSet()) { it.id }
        val claimed = HashSet<Long>()
        return list.mapNotNull { a ->
            val b = s.visible.filter { it.id !in s.trashed && pair(a, it) }.singleOrNull() ?: return@mapNotNull null
            if (b.id in chosen || !claimed.add(b.id)) null else RawPair(a.item.ref, b.item.ref, ext(b) in raw)
        }
    }
}

@Singleton
class FakeTrashRepository @Inject constructor(private val world: FakeWorld) : TrashRepository {
    private fun items(s: FakeWorld.State): List<TrashedItem> {
        val now = world.nowMs()
        return s.trashed.entries.sortedWith(compareBy({ it.value }, { it.key })).mapNotNull { (id, at) ->
            val m = s.byId[id] ?: return@mapNotNull null
            val expires = at + 30 * FakeWorld.DAY_MS
            TrashedItem(world.item(s, m), expires, ((expires - now) / FakeWorld.DAY_MS).toInt().coerceAtLeast(0))
        }
    }

    override fun trash(): Flow<PagingData<TrashedItem>> =
        world.both.map { (s, _) -> items(s) }.distinctUntilChanged().flatMapLatest { it.asPagingFlow() }

    override fun summary(): Flow<TrashSummary> = world.both.map { (s, _) ->
        items(s).let { list -> TrashSummary(list.size, list.sumOf { it.item.sizeBytes }) }
    }.distinctUntilChanged()
}

@Singleton
class FakePermissionState @Inject constructor(private val world: FakeWorld) : PermissionState {
    override fun media(): Flow<AccessLevel> = world.scenarios.scenario.map { it.access.toLevel() }.distinctUntilChanged()
    override fun manageMediaGranted(): Flow<Boolean> = world.scenarios.scenario.map { !it.requireSystemConfirmation }.distinctUntilChanged()
    override fun notificationsGranted(): Flow<Boolean> = world.scenarios.scenario.map { true }.distinctUntilChanged()
    override fun mediaLocationGranted(): Flow<Boolean> = world.scenarios.scenario.map { it.access.toLevel() != AccessLevel.NONE }.distinctUntilChanged()
    override suspend fun refresh() = world.latency()
}

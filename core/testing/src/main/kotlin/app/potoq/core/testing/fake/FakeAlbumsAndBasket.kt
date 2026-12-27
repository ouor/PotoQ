package app.potoq.core.testing.fake

import androidx.paging.PagingData
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.PlaceRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumOverview
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.AppChip
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PdfFile
import app.potoq.core.model.PdfProgress
import app.potoq.core.model.PlaceSuggestion
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SentEvent
import app.potoq.core.model.SentRecord
import app.potoq.core.model.ShareSession
import app.potoq.core.model.ShareTarget
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.model.TrashSummary
import app.potoq.core.testing.paging.asPagingFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FakeAlbumRepository @Inject constructor(private val world: FakeWorld) : AlbumRepository {

    private fun summary(s: FakeWorld.State, id: AlbumId): AlbumSummary? {
        val items = world.filtered(s, MediaFilter(MediaSurface.ALBUM, album = id))
        return when (id) {
            is AlbumId.Basic -> AlbumSummary(id, AlbumType.BASIC, null, items.size, items.firstOrNull()?.item?.ref, basic = id.kind)
            is AlbumId.Folder -> {
                val any = s.media.firstOrNull { it.bucketId == id.bucketId } ?: return null
                AlbumSummary(id, AlbumType.FOLDER, any.bucketName, items.size, items.firstOrNull()?.item?.ref,
                    id.bucketId in s.protectedFolders, id.bucketId in s.archivedFolders)
            }
            is AlbumId.Stored -> {
                val a = s.albums[id.id] ?: return null
                AlbumSummary(id, a.type, a.name, items.size, items.firstOrNull()?.item?.ref, a.isProtected, a.isArchived, category = a.category)
            }
        }
    }

    /** 폴더 전부를 한 번 훑어 묶는다(폴더마다 전체를 훑지 않음). 순서는 사진 순서 그대로(첫 장 = 대표). */
    private fun folderSummaries(s: FakeWorld.State): List<AlbumSummary> {
        val all = MediaFilter(MediaSurface.ALBUM)
        return s.media.filter { world.matches(s, it, all) }.groupBy { it.bucketId }.map { (bucket, items) ->
            AlbumSummary(AlbumId.Folder(bucket), AlbumType.FOLDER, items.first().bucketName, items.size, items.first().item.ref,
                bucket in s.protectedFolders, bucket in s.archivedFolders)
        }
    }

    override fun albums(): Flow<AlbumOverview> = world.both.map { (s, _) ->
        fun stored(type: AlbumType) = s.albums.values.filter { it.type == type }.sortedBy { it.id }.mapNotNull { summary(s, AlbumId.Stored(it.id)) }
        val trash = s.trashed.keys.mapNotNull { s.byId[it] }
        AlbumOverview(
            basics = listOf(BasicAlbum.FAVORITES, BasicAlbum.VIDEOS, BasicAlbum.RECENT).mapNotNull { summary(s, AlbumId.Basic(it)) },
            categories = stored(AlbumType.CATEGORY),
            places = stored(AlbumType.PLACE),
            placeSuggestionCount = placeSuggestionGroups(s).size,
            userAlbums = stored(AlbumType.USER),
            smartAlbums = stored(AlbumType.SMART),
            folders = folderSummaries(s),
            archive = summary(s, AlbumId.Basic(BasicAlbum.ARCHIVE))!!,
            trash = TrashSummary(trash.size, trash.sumOf { it.item.sizeBytes }),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default) // 전체 사진을 훑는 계산: 메인 스레드에서 돌면 ANR

    override fun album(id: AlbumId): Flow<AlbumSummary?> = world.both.map { (s, _) -> summary(s, id) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun inAlbum(id: AlbumId, filter: MediaFilter) = filter.copy(album = id, surface = MediaSurface.ALBUM)

    override fun layout(id: AlbumId, filter: MediaFilter): Flow<TimelineLayout> =
        world.both.map { (s, _) -> world.timelineOf(s, inAlbum(id, filter)).first }.distinctUntilChanged().flowOn(Dispatchers.Default)

    override fun items(id: AlbumId, filter: MediaFilter): Flow<PagingData<TimelineRow>> =
        world.both.map { (s, _) -> world.timelineOf(s, inAlbum(id, filter)).second }.distinctUntilChanged().flatMapLatest { it.asPagingFlow() }

    override suspend fun refs(id: AlbumId, filter: MediaFilter): List<MediaRef> =
        world.filtered(world.current, inAlbum(id, filter)).map { it.item.ref }

    override fun appChips(id: AlbumId): Flow<List<AppChip>> = world.both.map { (s, _) ->
        world.filtered(s, inAlbum(id, MediaFilter(MediaSurface.ALBUM))).mapNotNull { it.screenshotApp }.groupingBy { it }.eachCount()
            .map { (app, n) -> AppChip(app, n) }.sortedByDescending { it.count }
    }.distinctUntilChanged()

    override suspend fun create(name: String, initial: List<MediaRef>): Long {
        require(name.isNotBlank()) { "album name is blank" }
        world.latency()
        var id = 0L
        world.update { s ->
            id = (s.albums.keys.maxOrNull() ?: 0) + 1
            s.copy(albums = s.albums + (id to FakeAlbum(id, AlbumType.USER, name.trim(), members = initial.map { it.id }.distinct())))
        }
        return id
    }

    private fun edit(albumId: Long, transform: (FakeAlbum) -> FakeAlbum) = world.update { s ->
        val a = s.albums[albumId] ?: return@update s
        s.copy(albums = s.albums + (albumId to transform(a)))
    }

    override suspend fun rename(albumId: Long, name: String) {
        require(name.isNotBlank()) { "album name is blank" }
        edit(albumId) { it.copy(name = name.trim()) }
    }

    override suspend fun delete(albumId: Long) = world.update { s -> s.copy(albums = s.albums - albumId) }

    override suspend fun add(albumId: Long, refs: Collection<MediaRef>) = edit(albumId) { a ->
        val ids = refs.map { it.id }
        a.copy(members = a.members + ids.filterNot { it in a.members }, excluded = a.excluded - ids.toSet())
    }

    override suspend fun remove(albumId: Long, refs: Collection<MediaRef>) = edit(albumId) { a ->
        val ids = refs.map { it.id }.toSet()
        if (a.type == AlbumType.USER) a.copy(members = a.members.filterNot { it in ids }) else a.copy(members = a.members.filterNot { it in ids }, excluded = a.excluded + ids)
    }

    override suspend fun setProtected(id: AlbumId, on: Boolean) = when (id) {
        is AlbumId.Stored -> edit(id.id) { it.copy(isProtected = on) }
        is AlbumId.Folder -> world.update { s -> s.copy(protectedFolders = if (on) s.protectedFolders + id.bucketId else s.protectedFolders - id.bucketId) }
        is AlbumId.Basic -> throw IllegalArgumentException("basic albums cannot be protected")
    }

    override suspend fun setArchived(id: AlbumId, on: Boolean) = when (id) {
        is AlbumId.Stored -> edit(id.id) { it.copy(isArchived = on) }
        is AlbumId.Folder -> world.update { s -> s.copy(archivedFolders = if (on) s.archivedFolders + id.bucketId else s.archivedFolders - id.bucketId) }
        is AlbumId.Basic -> throw IllegalArgumentException("basic albums cannot be archived")
    }

    override suspend fun excludeFromCategory(category: Category, refs: Collection<MediaRef>) = world.update { s ->
        val next = s.categoryExcluded.toMutableMap()
        refs.forEach { next[it.id] = next[it.id].orEmpty() + category }
        val over = s.categoryOverride.mapValues { (id, set) -> if (refs.any { it.id == id }) set - category else set }
        s.copy(categoryExcluded = next, categoryOverride = over)
    }

    override suspend fun includeInCategory(category: Category, refs: Collection<MediaRef>) = world.update { s ->
        val next = s.categoryOverride.toMutableMap()
        refs.forEach { next[it.id] = next[it.id].orEmpty() + category }
        val ex = s.categoryExcluded.mapValues { (id, set) -> if (refs.any { it.id == id }) set - category else set }
        s.copy(categoryOverride = next, categoryExcluded = ex)
    }

    override fun fillSuggestions(albumId: Long): Flow<List<MediaItem>> = world.both.map { (s, _) ->
        val a = s.albums[albumId] ?: return@map emptyList()
        val members = world.albumMembers(s, a)
        val topics = members.mapNotNull { s.byId[it]?.topic }.toSet()
        val analyzed = world.analyzedIds(s)
        s.visible.filter { it.id !in members && it.id in analyzed && it.topic in topics }.take(20).map { world.item(s, it) }
    }.distinctUntilChanged()

    override suspend fun smartQuery(albumId: Long): SearchQuery? = world.current.albums[albumId]?.query

    override suspend fun updateSmartQuery(albumId: Long, query: SearchQuery) = edit(albumId) { it.copy(query = query) }
}

/** 제안 대상 장소 묶음(사진 목록만, 후보 계산 없음) — 앨범 탭 [제안 N] 은 이것만 센다. */
internal fun placeSuggestionGroups(s: FakeWorld.State): Map<Int, List<FakeMedia>> {
    val accepted = s.albums.values.mapNotNull { it.place }.toSet()
    return s.visible.filter { it.place != null && it.place !in accepted && it.place.toLong() !in s.dismissedPlaces }
        .groupBy { it.place!! }
        .filter { it.value.size >= 50 || (s.media.size < 1000 && it.value.size >= 5) }
}

internal fun placeSuggestions(world: FakeWorld, s: FakeWorld.State): List<PlaceSuggestion> {
    val groups = placeSuggestionGroups(s)
    if (groups.isEmpty()) return emptyList()
    val noLocationByDay = s.visible.filter { !it.hasLocation }.groupBy { it.item.dayKey }
    return groups.map { (place, list) ->
        val near = list.groupBy { it.item.dayKey }.flatMap { (day, shots) ->
            noLocationByDay[day].orEmpty().filter { m -> shots.any { kotlin.math.abs(it.item.takenAt - m.item.takenAt) < 30 * 60_000 } }
        }.distinctBy { it.id }
        PlaceSuggestion(place.toLong(), list.size, list.minOf { it.item.takenAt }, list.maxOf { it.item.takenAt },
            list.take(6).map { it.item.ref }, near.take(12).map { world.item(s, it) })
    }
}

@Singleton
class FakePlaceRepository @Inject constructor(private val world: FakeWorld) : PlaceRepository {
    override fun suggestions(): Flow<List<PlaceSuggestion>> = world.both.map { (s, _) -> placeSuggestions(world, s) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    override suspend fun accept(id: Long, name: String, extraRefs: Collection<MediaRef>): Long {
        require(name.isNotBlank()) { "album name is blank" }
        var newId = 0L
        world.update { s ->
            newId = (s.albums.keys.maxOrNull() ?: 0) + 1
            s.copy(albums = s.albums + (newId to FakeAlbum(newId, AlbumType.PLACE, name.trim(), place = id.toInt(), members = extraRefs.map { it.id })))
        }
        return newId
    }

    override suspend fun dismiss(id: Long, forever: Boolean) = world.update { s -> s.copy(dismissedPlaces = s.dismissedPlaces + id) }
}

private val FAKE_CHOSEN = ShareTarget("com.kakao.talk", "KakaoTalk")

@Singleton
class FakeBasketRepository @Inject constructor(
    private val world: FakeWorld,
    private val albums: FakeAlbumRepository,
) : BasketRepository {
    private val sessions = AtomicLong(1)

    override fun basket(): Flow<List<MediaItem>> = world.both.map { (s, _) ->
        s.basket.mapNotNull { id -> s.byId[id]?.takeIf { it.id !in s.trashed }?.let { world.item(s, it) } }
    }.distinctUntilChanged()

    override suspend fun add(refs: Collection<MediaRef>) = world.update { s ->
        s.copy(basket = s.basket + refs.map { it.id }.distinct().filterNot { it in s.basket })
    }

    override suspend fun remove(refs: Collection<MediaRef>) = world.update { s -> s.copy(basket = s.basket - refs.map { it.id }.toSet()) }

    override suspend fun move(from: Int, to: Int) = world.update { s ->
        require(from in s.basket.indices && to in s.basket.indices) { "move $from -> $to out of ${s.basket.size}" }
        s.copy(basket = s.basket.toMutableList().apply { add(to, removeAt(from)) })
    }

    override suspend fun clear() = world.update { it.copy(basket = emptyList()) }

    override suspend fun saveAsAlbum(name: String): Long = albums.create(name, world.current.basket.mapNotNull { world.current.byId[it]?.item?.ref })

    private val sent = MutableSharedFlow<SentEvent>(extraBufferCapacity = 8)

    /**
     * 가짜에는 시스템 선택기가 없다. [target] 없이 부르면 선택기에서 [FAKE_CHOSEN] 을 고른 것으로 치고
     * 곧바로 기록·[sentEvents] 를 낸다(실제 구현의 선택기 콜백 경로와 같은 결과).
     */
    override suspend fun prepareShare(refs: List<MediaRef>, stripLocation: Boolean, target: ShareTarget?): ShareSession {
        world.latency()
        val session = ShareSession(sessions.getAndIncrement(), refs, stripLocation, PlatformRequest(FakePlatformHandle("share", refs.size)))
        if (target == null) {
            recordSent(session, FAKE_CHOSEN)
            sent.tryEmit(SentEvent(session.id, FAKE_CHOSEN, refs.size))
        }
        return session
    }

    override fun sentEvents(): Flow<SentEvent> = sent.asSharedFlow()

    override suspend fun recordSent(session: ShareSession, target: ShareTarget) = world.update { s ->
        var nextId = (s.sent.maxOfOrNull { it.id } ?: 0) + 1
        val now = world.nowMs()
        s.copy(
            sent = s.sent + session.refs.map { SentRecord(nextId++, it, target.packageName, target.label, now) },
            recentTargets = (listOf(target) + s.recentTargets.filterNot { it.packageName == target.packageName }).take(3),
        )
    }

    override fun recentTargets(): Flow<List<ShareTarget>> = world.both.map { (s, _) -> s.recentTargets }.distinctUntilChanged()

    override suspend fun buildPdf(name: String, onProgress: (PdfProgress) -> Unit): PdfFile {
        val pages = world.current.basket.size
        check(pages > 0) { "basket is empty" }
        for (i in 1..pages) {
            delay(20)
            onProgress(PdfProgress(i, pages))
        }
        return PdfFile("fake-pdf-${world.nowMs()}", name.ifBlank { "바구니" } + ".pdf", pages, pages * 450_000L)
    }

    override suspend fun savePdfToDownloads(pdf: PdfFile): ActionResult {
        world.latency()
        return if (world.scenarios.current.failWrites) ActionResult.Failed(FailReason.IO_ERROR) else ActionResult.Done
    }

    override suspend fun sharePdf(pdf: PdfFile): ShareSession =
        ShareSession(sessions.getAndIncrement(), emptyList(), false, PlatformRequest(FakePlatformHandle("share-pdf", 1)))
}

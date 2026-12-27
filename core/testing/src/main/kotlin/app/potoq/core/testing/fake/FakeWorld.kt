package app.potoq.core.testing.fake

import app.potoq.core.common.time.Clock
import app.potoq.core.common.time.DayKeys
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.model.MotionKind
import app.potoq.core.model.PickProgress
import app.potoq.core.model.SearchHistoryEntry
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchSort
import app.potoq.core.model.SentFilter
import app.potoq.core.model.SentRecord
import app.potoq.core.model.ShareTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Fake 사진 한 장 + 화면에 드러나는 분석 결과(분류·글자·묶음 등). */
data class FakeMedia(
    val item: MediaItem,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String,
    val displayName: String,
    /** 의미 검색·비슷한 사진에 쓰는 "주제"([FakeTopics]). 같은 주제끼리 비슷하다. */
    val topic: Int,
    val category: Category?,
    val ocr: String?,
    val sharpness: Float,
    val hasLocation: Boolean,
    val place: Int?,
    val burst: Long?,
    /** 이 사진이 사본이면 원본 id(카톡 압축본 등, R-02·O-06). */
    val duplicateOf: Long?,
    val screenshotApp: String?,
) {
    val id: Long get() = item.ref.id

    /** 검색용으로 한 번만 정규화한 글자(4만 장에서 질의마다 다시 만들지 않게). */
    internal val normOcr: String? by lazy(LazyThreadSafetyMode.PUBLICATION) { ocr?.let(FakeSearch::normalize) }
    internal val normName: String by lazy(LazyThreadSafetyMode.PUBLICATION) { FakeSearch.normalize(displayName) }
}

data class FakeAlbum(
    val id: Long,
    val type: AlbumType,
    val name: String?,
    val category: Category? = null,
    val members: List<Long> = emptyList(),
    val excluded: Set<Long> = emptySet(),
    val isProtected: Boolean = false,
    val isArchived: Boolean = false,
    val query: SearchQuery? = null,
    val place: Int? = null,
)

/** 주제 표. 키워드가 검색어에 들어 있으면 그 주제 사진이 "말로 찾기" 결과에 높게 나온다. */
object FakeTopics {
    val keywords: List<List<String>> = listOf(
        listOf("눈사람", "눈", "snowman", "겨울"),
        listOf("강아지", "개", "dog", "puppy"),
        listOf("고양이", "cat"),
        listOf("바다", "해변", "beach", "sea"),
        listOf("음식", "맛집", "파스타", "food"),
        listOf("노을", "하늘", "sunset", "sky"),
        listOf("수영장", "수영", "pool"),
        listOf("욕실", "배관", "타일", "현장"),
        listOf("카페", "커피", "라떼", "coffee"),
        listOf("꽃", "벚꽃", "flower"),
        listOf("산", "등산", "mountain"),
        listOf("생일", "케이크", "cake"),
        listOf("자동차", "차", "car"),
        listOf("필기", "노트", "칠판", "슬라이드", "회계원리"),
        listOf("영수증", "receipt", "계산서", "우유"),
        listOf("대화", "카톡", "채팅"),
        listOf("주문", "쿠팡", "배송", "배민"),
        listOf("스크린샷", "캡처"),
    )
    const val CAMERA_TOPICS = 13 // 0..12 일상 사진
    const val SLIDE = 13
    const val RECEIPT = 14
    const val CHAT = 15
    const val SHOPPING = 16
    const val OTHER_CAPTURE = 17
}

/**
 * 모든 Fake 가 함께 쓰는 가짜 세계. 한 Fake 의 동작(휴지통·앨범 담기)이 다른 Fake 결과에 그대로 드러난다.
 * 라이브러리 크기([FakeScenario.library])마다 따로 만들어 두고, 시나리오를 바꾸면 그 세계로 갈아탄다.
 * 생성은 결정적이다(같은 크기·같은 날이면 같은 사진).
 */
@Singleton
class FakeWorld(
    val scenarios: FakeScenarioStore,
    val clock: Clock,
    val zone: ZoneId,
) {
    @Inject
    constructor(scenarios: FakeScenarioStore) : this(scenarios, Clock.SYSTEM, ZoneId.systemDefault())

    data class State(
        /** 최신순(sortKey 내림차순). 휴지통에 간 것도 들어 있다([trashed]). */
        val media: List<FakeMedia>,
        val trashed: Map<Long, Long> = emptyMap(),
        val archived: Set<Long> = emptySet(),
        val albums: Map<Long, FakeAlbum> = emptyMap(),
        val protectedFolders: Set<Long> = emptySet(),
        val archivedFolders: Set<Long> = emptySet(),
        /** 설정 › 분석할 폴더에서 뺀 폴더. */
        val analysisExcludedFolders: Set<Long> = emptySet(),
        val basket: List<Long> = emptyList(),
        val memos: Map<Long, String> = emptyMap(),
        val sent: List<SentRecord> = emptyList(),
        val recentTargets: List<ShareTarget> = emptyList(),
        val history: List<SearchHistoryEntry> = emptyList(),
        val picks: Map<Long, PickProgress> = emptyMap(),
        val dismissedPlaces: Set<Long> = emptySet(),
        val categoryOverride: Map<Long, Set<Category>> = emptyMap(),
        val categoryExcluded: Map<Long, Set<Category>> = emptyMap(),
    ) {
        val byId: Map<Long, FakeMedia> by lazy { media.associateBy { it.id } }
        val visible: List<FakeMedia> by lazy { media.filter { it.id !in trashed } }
        /** 부분 접근(AccessScenario.PARTIAL)일 때 보이는 24장. */
        val partialIds: Set<Long> by lazy { visible.take(24).map { it.id }.toSet() }
    }

    private val worlds = ConcurrentHashMap<LibrarySize, MutableStateFlow<State>>()

    private fun flowFor(size: LibrarySize) = worlds.getOrPut(size) { MutableStateFlow(FakeLibraryGenerator(clock, zone).generate(size)) }

    val state: Flow<State> = scenarios.scenario.map { it.library }.distinctUntilChanged().flatMapLatest { flowFor(it) }

    val current: State get() = flowFor(scenarios.current.library).value

    /** 세계 + 시나리오. 둘 중 하나가 바뀌면 다시 방출한다. */
    val both: Flow<Pair<State, FakeScenario>> = combine(state, scenarios.scenario) { s, sc -> s to sc }

    /** 시나리오의 인공 지연. */
    suspend fun latency() {
        val ms = scenarios.current.latencyMs
        if (ms > 0) delay(ms)
    }

    fun update(transform: (State) -> State) = flowFor(scenarios.current.library).update(transform)

    fun nowMs(): Long = clock.nowMs()

    // ---- 계산 도우미 (여러 Fake 가 공유) ----

    fun categoriesOf(s: State, m: FakeMedia): Set<Category> {
        val base = setOfNotNull(m.category) + s.categoryOverride[m.id].orEmpty()
        return base - s.categoryExcluded[m.id].orEmpty()
    }

    fun isSent(s: State, id: Long) = s.sent.any { it.ref.id == id }

    fun isArchived(s: State, m: FakeMedia): Boolean =
        m.id in s.archived || m.bucketId in s.archivedFolders ||
            s.albums.values.any { it.isArchived && m.id in albumMembers(s, it) }

    fun isProtected(s: State, m: FakeMedia): Boolean =
        m.bucketId in s.protectedFolders || Category.RECEIPT_DOCUMENT in categoriesOf(s, m) ||
            s.albums.values.any { it.isProtected && m.id in albumMembers(s, it) }

    /**
     * 앨범 구성원 id(최신순). 자동 앨범은 조건에서 계산하고 제외 목록을 뺀다.
     * matches()·isArchived() 가 사진마다 부르므로 상태(같은 객체)별로 기억한다 — 안 하면 앨범 탭이 O(사진²).
     */
    fun albumMembers(s: State, a: FakeAlbum): Set<Long> {
        val cache = synchronized(this) {
            if (memberCacheState !== s) {
                memberCacheState = s
                memberCache = java.util.concurrent.ConcurrentHashMap()
            }
            memberCache
        }
        cache[a.id]?.let { return it }
        // 저장한 검색 앨범은 검색으로 계산하고, 검색 조건(matches)은 보관·보호 앨범 구성원을 본다.
        // 그 앨범 자신이 보관·보호면 자기 자신을 다시 계산하게 되므로, 계산 중인 앨범은 비어 있는 것으로 본다.
        val inProgress = computing.get()
        if (!inProgress.add(a.id)) return emptySet()
        try {
            return cache.getOrPut(a.id) { computeAlbumMembers(s, a) }
        } finally {
            inProgress.remove(a.id)
        }
    }

    private val computing = ThreadLocal.withInitial { HashSet<Long>() }

    @Volatile private var memberCacheState: State? = null
    @Volatile private var memberCache = java.util.concurrent.ConcurrentHashMap<Long, Set<Long>>()

    private fun computeAlbumMembers(s: State, a: FakeAlbum): Set<Long> = when (a.type) {
        AlbumType.CATEGORY -> a.category?.let { c -> s.visible.filter { inCategory(s, it, c, analyzedOnly = true) }.map { it.id }.toSet() }.orEmpty()
        AlbumType.PLACE -> (s.visible.filter { it.place == a.place }.map { it.id } + a.members).toSet() - a.excluded
        // 실제와 같다: 자동 항목 = 검색 첫 화면 결과(조건·접근 범위·관련도 0.3 접기 반영, "그 밖의 결과" 제외) - 뺀 사진.
        // 검색은 분석 제외 폴더 사진을 숨기므로 실제의 "자동 항목 중 제외 폴더 숨김"(hideExcludedAuto)과 같다. 직접 넣은 항목([FakeAlbum.members])은 그대로.
        AlbumType.SMART -> (
            a.query?.takeUnless { it.isEmpty }
                ?.let { q -> searchScores(s, q, semanticDone = true).filter { onFirstScreen(q, it.second.score) }.mapTo(HashSet()) { it.first.id } - a.excluded }
                .orEmpty() + a.members
            )
        else -> a.members.toSet()
    }

    fun isAnalysisExcluded(s: State, m: FakeMedia): Boolean = m.bucketId in s.analysisExcludedFolders

    /**
     * 분류 소속(MediaFilterSql.categoryOf 와 같다): 사용자 넣기가 있거나, 분석 결과가 그 분류이고 빼기가 없다.
     * [analyzedOnly] = 분석 결과 쪽은 분석 제외 폴더 사진을 빼고 본다(분류 앨범).
     */
    fun inCategory(s: State, m: FakeMedia, c: Category, analyzedOnly: Boolean = false): Boolean =
        c in s.categoryOverride[m.id].orEmpty() ||
            (m.category == c && !(analyzedOnly && isAnalysisExcluded(s, m)) && c !in s.categoryExcluded[m.id].orEmpty())

    fun accessible(s: State, m: FakeMedia): Boolean = when (scenarios.current.access) {
        AccessScenario.NONE -> false
        AccessScenario.PARTIAL -> m.id in s.partialIds
        AccessScenario.FULL -> true
    }

    fun matches(s: State, m: FakeMedia, f: MediaFilter): Boolean {
        if (m.id in s.trashed || !accessible(s, m)) return false
        val item = m.item
        if (f.period != null && item.takenAt !in f.period!!) return false
        if (f.kinds.isNotEmpty() && f.kinds.none { kindMatches(s, m, it) }) return false
        if (f.sources.isNotEmpty() && item.source !in f.sources) return false
        if (f.screenshotApps.isNotEmpty() && m.screenshotApp !in f.screenshotApps) return false
        when (f.sent) {
            SentFilter.ANY -> Unit
            SentFilter.SENT -> if (!isSent(s, m.id)) return false
            SentFilter.NOT_SENT -> if (isSent(s, m.id)) return false
        }
        if (f.photosOnly && (item.source == MediaSource.SCREENSHOT || Category.RECEIPT_DOCUMENT in categoriesOf(s, m))) return false
        // 보여 주는 곳 규칙(MediaFilterSql.where 와 같다, FilterRuleContract 가 대조한다).
        if (f.surface.hidesArchived && isArchived(s, m)) return false
        if (f.surface.hidesAnalysisExcluded && isAnalysisExcluded(s, m)) return false
        return when (val album = f.album) {
            null -> true
            is AlbumId.Folder -> m.bucketId == album.bucketId
            is AlbumId.Stored -> s.albums[album.id]?.let { m.id in albumMembers(s, it) } ?: false
            is AlbumId.Basic -> when (album.kind) {
                BasicAlbum.FAVORITES -> item.isFavorite
                BasicAlbum.VIDEOS -> item.kind == MediaKind.VIDEO
                BasicAlbum.RECENT -> item.takenAt >= nowMs() - 30L * DAY_MS
                BasicAlbum.ARCHIVE -> isArchived(s, m)
            }
        }
    }

    private fun kindMatches(s: State, m: FakeMedia, chip: KindChip) = when (chip) {
        KindChip.PHOTO -> m.item.kind == MediaKind.IMAGE && m.item.source != MediaSource.SCREENSHOT
        KindChip.VIDEO -> m.item.kind == MediaKind.VIDEO
        KindChip.SCREENSHOT -> m.item.source == MediaSource.SCREENSHOT
        KindChip.RECEIPT_DOCUMENT, KindChip.SLIDE_NOTE, KindChip.CHAT_CAPTURE, KindChip.SHOPPING_CAPTURE -> chip.category!! in categoriesOf(s, m)
    }

    fun filtered(s: State, f: MediaFilter): List<FakeMedia> = s.media.filter { matches(s, it, f) }

    /** 검색이 맞춘 사진과 점수(조건 통과 + 점수 0.05 이상). [FakeSearchRepository] 와 저장한 검색 앨범이 같이 쓴다. */
    internal fun searchScores(s: State, query: SearchQuery, semanticDone: Boolean): List<Pair<FakeMedia, FakeSearch.Score>> {
        val candidates = filtered(s, query.filter)
        if (query.text.isBlank()) return candidates.map { it to CONDITION_ONLY }
        val semanticAvailable = modelReady()
        val analyzed = analyzedIds(s)
        val prepared = FakeSearch.Prepared(query.text)
        return candidates.mapNotNull { m ->
            val isAnalyzed = m.id in analyzed
            val sc = FakeSearch.score(m, prepared, semantic = semanticAvailable && semanticDone && isAnalyzed, ocrDone = isAnalyzed, memo = s.memos[m.id])
            if (sc.score < 0.05f) null else m to sc
        }
    }

    /** 첫 화면에 남는가: 조건만 있거나 날짜순이면 전부, 아니면 관련도 [FOLD] 이상(아래는 "그 밖의 결과"). */
    internal fun onFirstScreen(query: SearchQuery, score: Float): Boolean =
        query.text.isBlank() || query.sort == SearchSort.DATE || score >= FOLD

    /** 분석이 끝난 사진 수. 최근 것부터 분석된다(X-01). */
    fun analyzedCount(total: Int): Int = (total * analysisFraction(scenarios.current.analysis)).toInt()

    fun analyzedIds(s: State): Set<Long> {
        val visible = s.visible.filter { accessible(s, it) }
        if (!modelReady()) return emptySet()
        return visible.take(analyzedCount(visible.size)).map { it.id }.toSet()
    }

    fun modelReady(): Boolean = scenarios.current.model.let { it == ModelScenario.READY || it == ModelScenario.READY_SLOW_CPU }

    fun item(s: State, m: FakeMedia): MediaItem = m.item.copy(isSent = isSent(s, m.id))

    companion object {
        const val DAY_MS = 86_400_000L
        /** 검색 첫 화면 관련도 하한. 아래는 "그 밖의 결과"로 접힌다. */
        const val FOLD = 0.3f
        private val CONDITION_ONLY = FakeSearch.Score(1f, emptySet(), null)
        const val ID_BASE = 1_000_000L

        fun analysisFraction(a: AnalysisScenario): Float = when (a) {
            AnalysisScenario.NOT_STARTED -> 0f
            AnalysisScenario.RUNNING, AnalysisScenario.PAUSED_THERMAL, AnalysisScenario.PAUSED_USER -> 0.62f
            AnalysisScenario.WAITING_FOR_CHARGER -> 0.30f
            AnalysisScenario.JUST_COMPLETED, AnalysisScenario.DONE -> 1f
        }
    }
}

/** 결정적 가짜 라이브러리 생성기. */
internal class FakeLibraryGenerator(private val clock: Clock, private val zone: ZoneId) {

    private data class Bucket(val id: Long, val name: String, val path: String)

    private val camera = Bucket(1, "Camera", "DCIM/Camera/")
    private val kakao = Bucket(2, "KakaoTalk", "Pictures/KakaoTalk/")
    private val screenshots = Bucket(3, "Screenshots", "DCIM/Screenshots/")
    private val download = Bucket(4, "Download", "Download/")
    private val instagram = Bucket(5, "Instagram", "Pictures/Instagram/")

    private val receiptTexts = listOf(
        "서울우유 1L 2,980\n바나나 3,500\n합계 48,000",
        "스타벅스 강남점\n아메리카노 4,500\n합계 9,000",
        "OO철물 배관 자재\n엘보 15A 12개\n합계 132,000",
        "이마트 영수증\n계란 30구 8,980\n합계 61,200",
    )
    private val slideTexts = listOf("회계원리 3장 재무상태표\n자산 = 부채 + 자본", "경영학원론 5주차\nSWOT 분석", "중간고사 범위\n1장~6장")
    private val chatTexts = listOf("내일 3시에 만나요\n네 알겠습니다", "사진 보내줘\n지금 보낼게", "현장 마감 몇 시예요?\n6시요")
    private val shopTexts = listOf("주문번호 2026120512\n결제금액 32,900원\n배송 시작", "배달의민족 주문 완료\n치킨 1마리 21,000원", "쿠팡 로켓배송\n도착 예정 12월 3일")
    private val apps = listOf("KakaoTalk" to 40, "Coupang" to 20, "Instagram" to 15, "NaverMap" to 10, "Baemin" to 15)

    fun generate(size: LibrarySize): FakeWorld.State {
        val rnd = Random(20_261_225 + size.ordinal)
        val target = size.count
        val media = ArrayList<FakeMedia>(target)
        val today = LocalDate.now(java.time.Clock.fixed(java.time.Instant.ofEpochMilli(clock.nowMs()), zone))
        val perDayMean = (target / (3 * 365 * 0.55)).coerceIn(2.0, 30.0)
        var date = today
        var nextId = FakeWorld.ID_BASE + target
        var burstId = 1L
        val recentCamera = ArrayDeque<FakeMedia>()

        while (media.size < target) {
            if (rnd.nextFloat() < 0.55f || date == today) {
                val count = (1 + rnd.nextInt((perDayMean * 2).toInt())).coerceAtMost(target - media.size)
                val dayTopic = rnd.nextInt(FakeTopics.CAMERA_TOPICS)
                var minuteOfDay = 22 * 60 + rnd.nextInt(60)
                var burstLeft = 0
                var currentBurst: Long? = null
                repeat(count) {
                    if (burstLeft == 0) {
                        currentBurst = null
                        minuteOfDay -= 1 + rnd.nextInt(((14 * 60) / count).coerceAtLeast(2))
                        if (rnd.nextFloat() < 0.15f) {
                            burstLeft = 3 + rnd.nextInt(6)
                            currentBurst = burstId++
                        }
                    } else {
                        burstLeft--
                        if (burstLeft == 0) currentBurst = null
                    }
                    val time = LocalTime.of((minuteOfDay.coerceIn(6 * 60, 23 * 60 + 59) / 60), minuteOfDay.coerceIn(6 * 60, 23 * 60 + 59) % 60, rnd.nextInt(60))
                    val takenAt = date.atTime(time).atZone(zone).toInstant().toEpochMilli() - media.size // 정렬 키 유일
                    val m = makeOne(rnd, nextId--, takenAt, dayTopic, currentBurst, recentCamera)
                    media += m
                    if (m.item.source == MediaSource.CAMERA && m.item.kind == MediaKind.IMAGE) {
                        recentCamera.addLast(m)
                        if (recentCamera.size > 20) recentCamera.removeFirst()
                    }
                }
            }
            date = date.minusDays(1)
        }
        media.sortWith(compareByDescending<FakeMedia> { it.item.takenAt }.thenByDescending { it.id })
        // 사본은 원본보다 나중에 생기도록 위에서 recentCamera(이미 지나온 = 더 최근) 를 썼으므로 시간 순서만 맞추면 된다.

        val albums = buildMap {
            Category.entries.forEachIndexed { i, c -> put(i + 1L, FakeAlbum(i + 1L, AlbumType.CATEGORY, null, category = c, isProtected = c == Category.RECEIPT_DOCUMENT)) }
            if (media.isNotEmpty()) {
                val pool = media.filter { it.topic == 6 }.take(80).map { it.id }
                // 보호 앨범에 오늘 사진은 넣지 않는다: 사진 탭 "오늘 N장 고르기"(하루 고르기)가 가짜 데이터에서도 보이게.
                val todayKey = today.year * 10000 + today.monthValue * 100 + today.dayOfMonth
                val site = media.filter { it.topic == 7 && it.item.dayKey != todayKey }.take(120).map { it.id }
                val sea = media.filter { it.topic == 3 }.take(60).map { it.id }
                put(10L, FakeAlbum(10L, AlbumType.USER, "첫째 수영장", members = pool))
                put(11L, FakeAlbum(11L, AlbumType.USER, "OO아파트 현장", members = site, isProtected = true))
                put(12L, FakeAlbum(12L, AlbumType.USER, "제주 여행", members = sea))
                put(20L, FakeAlbum(20L, AlbumType.SMART, "우유 영수증", query = SearchQuery(text = "우유")))
                put(30L, FakeAlbum(30L, AlbumType.PLACE, "단골 카페", place = 1))
            }
        }
        val visibleIds = media.map { it.id }
        val sent = visibleIds.filterIndexed { i, _ -> i % 23 == 5 }.take(200).mapIndexed { i, id ->
            val m = media.first { it.id == id }
            SentRecord(i + 1L, m.item.ref, "com.kakao.talk", "카카오톡", m.item.takenAt + 3_600_000)
        }
        return FakeWorld.State(
            media = media,
            albums = albums,
            sent = sent,
            recentTargets = if (media.isEmpty()) emptyList() else listOf(
                ShareTarget("com.kakao.talk", "카카오톡"),
                ShareTarget("com.google.android.gm", "Gmail"),
                ShareTarget("com.samsung.android.app.notes", "Samsung Notes"),
            ),
            memos = media.filter { it.category == Category.RECEIPT_DOCUMENT }.take(3).associate { it.id to "부가세 신고용" },
            history = if (media.isEmpty()) emptyList() else listOf(
                SearchHistoryEntry(3, SearchQuery("눈사람"), clock.nowMs() - 3_600_000),
                SearchHistoryEntry(2, SearchQuery("지난달 영수증"), clock.nowMs() - 86_400_000),
                SearchHistoryEntry(1, SearchQuery("욕실 배관"), clock.nowMs() - 3 * 86_400_000),
            ),
            trashed = media.drop(5).take(if (media.size > 50) 12 else 0)
                .associate { it.id to clock.nowMs() - (it.id % 20) * FakeWorld.DAY_MS },
        )
    }

    private fun makeOne(rnd: Random, id: Long, takenAt: Long, dayTopic: Int, burst: Long?, recentCamera: ArrayDeque<FakeMedia>): FakeMedia {
        val roll = rnd.nextInt(100)
        val dayKey = DayKeys.of(takenAt, zone)
        fun image(src: MediaSource, b: Bucket, w: Int, h: Int, bytes: Long, topic: Int, category: Category? = null, ocr: String? = null,
                  app: String? = null, dupOf: Long? = null, name: String) = FakeMedia(
            item = MediaItem(
                ref = MediaRef(id, MediaKind.IMAGE), takenAt = takenAt, dayKey = dayKey, width = w, height = h,
                sizeBytes = bytes, durationMs = null, isFavorite = rnd.nextInt(100) < 3, source = src,
                mime = if (src == MediaSource.CAMERA) "image/heic" else "image/jpeg",
                motion = if (src == MediaSource.CAMERA && rnd.nextInt(100) < 20) MotionKind.HEIC_SEFD else MotionKind.NONE,
            ),
            bucketId = b.id, bucketName = b.name, relativePath = b.path, displayName = name,
            topic = topic, category = category, ocr = ocr,
            sharpness = if (burst == null && rnd.nextInt(100) < 2) 5f + rnd.nextFloat() * 35f else 200f + rnd.nextFloat() * 700f,
            hasLocation = src == MediaSource.CAMERA && rnd.nextInt(100) < 70,
            place = when (topic) { 8 -> 1; 6 -> 2; else -> null }.takeIf { src == MediaSource.CAMERA },
            burst = burst.takeIf { src == MediaSource.CAMERA }, duplicateOf = dupOf, screenshotApp = app,
        )
        val stamp = java.time.Instant.ofEpochMilli(takenAt).atZone(zone).let { "%04d%02d%02d_%02d%02d%02d".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute, it.second) }
        return when {
            burst != null || roll < 62 -> {
                val r2 = rnd.nextInt(100)
                when {
                    burst == null && r2 < 8 -> {
                        val big = rnd.nextInt(100) < 12
                        val dur = if (big) 300_000L + rnd.nextLong(1_500_000) else 5_000L + rnd.nextLong(120_000)
                        FakeMedia(
                            item = MediaItem(MediaRef(id, MediaKind.VIDEO), takenAt, dayKey, 3840, 2160, dur / 1000 * 2_600_000L,
                                dur, false, MediaSource.CAMERA, "video/mp4"),
                            bucketId = camera.id, bucketName = camera.name, relativePath = camera.path, displayName = "$stamp.mp4",
                            topic = dayTopic, category = null, ocr = null, sharpness = 500f, hasLocation = true,
                            place = null, burst = null, duplicateOf = null, screenshotApp = null,
                        )
                    }
                    burst == null && r2 < 11 -> image(MediaSource.CAMERA, camera, 4000, 3000, 3_200_000, FakeTopics.RECEIPT, Category.RECEIPT_DOCUMENT, receiptTexts[rnd.nextInt(receiptTexts.size)], name = "$stamp.heic")
                    burst == null && r2 < 13 -> image(MediaSource.CAMERA, camera, 4000, 3000, 3_500_000, FakeTopics.SLIDE, Category.SLIDE_NOTE, slideTexts[rnd.nextInt(slideTexts.size)], name = "$stamp.heic")
                    else -> image(MediaSource.CAMERA, camera, 4000, 3000, 2_800_000L + rnd.nextLong(3_000_000), if (rnd.nextInt(100) < 80) dayTopic else rnd.nextInt(FakeTopics.CAMERA_TOPICS), name = "$stamp.heic")
                }
            }
            roll < 75 -> {
                val original = recentCamera.takeIf { it.isNotEmpty() && rnd.nextInt(100) < 35 }?.let { it[rnd.nextInt(it.size)] }
                image(MediaSource.KAKAO, kakao, 1280, 960, 280_000L + rnd.nextLong(200_000), original?.topic ?: rnd.nextInt(FakeTopics.CAMERA_TOPICS),
                    dupOf = original?.id, name = "KakaoTalk_$stamp.jpg")
            }
            roll < 91 -> {
                val app = weighted(rnd, apps)
                val (topic, cat, text) = when (app) {
                    "KakaoTalk" -> Triple(FakeTopics.CHAT, Category.CHAT_CAPTURE, chatTexts[rnd.nextInt(chatTexts.size)])
                    "Coupang", "Baemin" -> Triple(FakeTopics.SHOPPING, Category.SHOPPING_CAPTURE, shopTexts[rnd.nextInt(shopTexts.size)])
                    else -> Triple(FakeTopics.OTHER_CAPTURE, Category.OTHER_SCREENSHOT, null)
                }
                image(MediaSource.SCREENSHOT, screenshots, 1440, 3088, 700_000L + rnd.nextLong(500_000), topic, cat, text, app = app, name = "Screenshot_${stamp}_$app.jpg")
            }
            roll < 97 -> image(MediaSource.DOWNLOAD, download, 1080, 1350, 400_000, rnd.nextInt(FakeTopics.CAMERA_TOPICS), name = "download_$id.jpg")
            else -> image(MediaSource.OTHER, instagram, 1080, 1080, 350_000, rnd.nextInt(FakeTopics.CAMERA_TOPICS), name = "IMG_$id.jpg")
        }
    }

    private fun weighted(rnd: Random, items: List<Pair<String, Int>>): String {
        var r = rnd.nextInt(items.sumOf { it.second })
        for ((v, w) in items) { if (r < w) return v; r -= w }
        return items.last().first
    }
}

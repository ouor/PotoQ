package app.potoq.core.testing.fake

import androidx.paging.PagingData
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.StorageRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisState
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.AnalysisStep
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.Category
import app.potoq.core.model.CleanupCard
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupMember
import app.potoq.core.model.CleanupReview
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.FailReason
import app.potoq.core.model.FeatureState
import app.potoq.core.model.Features
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.ModelFailReason
import app.potoq.core.model.ModelRequirements
import app.potoq.core.model.ModelSource
import app.potoq.core.model.ModelState
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.NetworkPurpose
import app.potoq.core.model.NetworkResult
import app.potoq.core.model.PauseReason
import app.potoq.core.model.PickProgress
import app.potoq.core.model.SentHeader
import app.potoq.core.model.Settings
import app.potoq.core.model.StorageUsage
import app.potoq.core.testing.paging.asPagingFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FakeCleanupRepository @Inject constructor(
    private val world: FakeWorld,
    private val actions: FakeMediaActions,
) : CleanupRepository {

    private fun eligible(s: FakeWorld.State, m: FakeMedia) =
        m.id !in s.trashed && world.accessible(s, m) && !m.item.isFavorite && !world.isProtected(s, m)

    private fun groupsOf(s: FakeWorld.State, kind: CleanupKind): List<CleanupGroup> {
        val analyzed = world.analyzedIds(s)
        val userAlbumIds = s.albums.values.filter { it.type == app.potoq.core.model.AlbumType.USER }.flatMap { it.members }.toSet()
        fun member(m: FakeMedia, recommended: Boolean) = CleanupMember(world.item(s, m), m.sharpness, recommended, m.id in userAlbumIds)
        val pool = s.visible.filter { eligible(s, it) && it.id in analyzed }
        return when (kind) {
            CleanupKind.SIMILAR_BURST -> pool.filter { it.burst != null }.groupBy { it.burst!! }.filter { it.value.size >= 2 }
                .map { (burst, list) ->
                    val best = list.maxBy { it.sharpness }
                    CleanupGroup(burst, kind, list.minOf { it.item.takenAt }, list.maxOf { it.item.takenAt },
                        list.map { member(it, it == best) }, list.sumOf { it.item.sizeBytes })
                }
            CleanupKind.DUPLICATE -> pool.filter { it.duplicateOf != null && s.byId[it.duplicateOf]?.let { o -> eligible(s, o) } == true }
                .map { copy ->
                    val original = s.byId.getValue(copy.duplicateOf!!)
                    CleanupGroup(1_000_000 + copy.id, kind, original.item.takenAt, copy.item.takenAt,
                        listOf(member(original, true), member(copy, false)), original.item.sizeBytes + copy.item.sizeBytes)
                }
            else -> throw IllegalArgumentException("$kind is not grouped")
        }.sortedByDescending { it.endMs }
    }

    private fun candidatesOf(s: FakeWorld.State, kind: CleanupKind, params: CandidateParams): List<MediaItem> {
        val analyzed = world.analyzedIds(s)
        val pool = s.visible.filter { eligible(s, it) }
        val cutoff = world.nowMs() - params.olderThanDays * FakeWorld.DAY_MS
        return when (kind) {
            CleanupKind.BLURRY -> pool.filter { it.id in analyzed && it.sharpness < 50f }
            CleanupKind.OLD_CAPTURE -> pool.filter { m ->
                m.item.takenAt < cutoff && world.categoriesOf(s, m).any { it == Category.SHOPPING_CAPTURE || it == Category.OTHER_SCREENSHOT }
            }
            CleanupKind.LARGE_VIDEO -> pool.filter { it.item.kind == MediaKind.VIDEO && it.item.sizeBytes > 100_000_000 }.sortedByDescending { it.item.sizeBytes }
            else -> throw IllegalArgumentException("$kind is grouped")
        }.map { world.item(s, it) }
    }

    override fun summary(params: CandidateParams): Flow<CleanupSummary> = world.both.map { (s, _) ->
        val analyzed = world.analyzedIds(s)
        val coverage = AnalysisCoverage(analyzed.size, s.visible.count { world.accessible(s, it) })
        val ready = world.modelReady()
        // L-one-count: 카드 수·용량 = 기본 동작이 휴지통에 보낼 사진(묶음은 reviewKeep 을 뺀 것). 확보 가능 = 그 합집합.
        val reclaim = HashMap<Long, Long>()
        val cards = CleanupKind.entries.filter { it.isCard }.map { kind ->
            if (kind.isGrouped) {
                val groups = if (ready) groupsOf(s, kind) else emptyList()
                val discard = CleanupReview(kind, groups).defaultDiscard.distinctBy { it.item.ref }
                discard.forEach { reclaim[it.item.ref.id] = it.item.sizeBytes }
                CleanupCard(kind, discard.size, discard.sumOf { it.item.sizeBytes }, groups.take(4).mapNotNull { it.recommended }, ready)
            } else {
                val list = if (ready || kind != CleanupKind.BLURRY) candidatesOf(s, kind, params) else emptyList()
                // 큰 동영상은 미리 고르지 않는다: 확보 가능에 0.
                if (kind != CleanupKind.LARGE_VIDEO) list.forEach { reclaim[it.ref.id] = it.sizeBytes }
                CleanupCard(kind, list.size, list.sumOf { it.sizeBytes }, list.take(4).map { it.ref }, ready || kind != CleanupKind.BLURRY)
            }
        }
        CleanupSummary(reclaim.values.sum(), cards, coverage,
            deviceFreeBytes = 38L shl 30, deviceTotalBytes = 256L shl 30)
    }.distinctUntilChanged()

    override fun groups(kind: CleanupKind): Flow<PagingData<CleanupGroup>> {
        require(kind.isGrouped) { "$kind is not grouped" }
        return world.both.map { (s, _) -> groupsOf(s, kind) }.distinctUntilChanged().flatMapLatest { it.asPagingFlow() }
    }

    override fun review(kind: CleanupKind): Flow<app.potoq.core.model.CleanupReview> {
        require(kind == CleanupKind.SIMILAR_BURST || kind == CleanupKind.DUPLICATE) { "$kind has no review" }
        return world.both.map { (s, _) -> app.potoq.core.model.CleanupReview(kind, groupsOf(s, kind)) }.distinctUntilChanged()
    }

    override suspend fun trashReview(kind: CleanupKind, discard: Collection<MediaRef>): app.potoq.core.model.ReviewApplied {
        require(kind == CleanupKind.SIMILAR_BURST || kind == CleanupKind.DUPLICATE) { "$kind has no review" }
        val members = groupsOf(world.current, kind).flatMap { g -> g.members.map { it.item.ref } }.toSet()
        val refs = discard.filter { it in members }.distinct()
        if (refs.isEmpty()) return app.potoq.core.model.ReviewApplied(ActionResult.Done, emptyList())
        return app.potoq.core.model.ReviewApplied(actions.trash(refs), refs)
    }

    override fun groupIds(kind: CleanupKind): Flow<List<Long>> =
        if (kind == CleanupKind.DAY_PICK) flowOf(emptyList())
        else world.both.map { (s, _) -> groupsOf(s, kind).map { it.id } }.distinctUntilChanged()

    override fun group(id: Long): Flow<CleanupGroup?> = world.both.map { (s, _) -> anyGroup(s, id) }.distinctUntilChanged()

    override fun candidates(kind: CleanupKind, params: CandidateParams): Flow<PagingData<MediaItem>> {
        require(!kind.isGrouped) { "$kind is grouped" }
        return world.both.map { (s, _) -> candidatesOf(s, kind, params) }.distinctUntilChanged().flatMapLatest { it.asPagingFlow() }
    }

    override suspend fun candidateRefs(kind: CleanupKind, params: CandidateParams): List<MediaRef> {
        require(!kind.isGrouped) { "$kind is grouped" }
        return candidatesOf(world.current, kind, params).map { it.ref }
    }

    /** 하루 고르기 묶음(가짜): id = DAY_GROUP_BASE + dayKey. group(id)·apply 가 같은 묶음을 찾는다. */
    override suspend fun dayPickGroup(dayKey: Int): Long? =
        dayGroup(world.current, dayKey)?.id

    private fun dayGroup(s: FakeWorld.State, dayKey: Int): CleanupGroup? {
        val list = s.visible.filter { eligible(s, it) && it.item.dayKey == dayKey && it.item.kind == MediaKind.IMAGE }
        if (list.size < 2) return null
        val best = list.maxBy { it.sharpness }
        return CleanupGroup(DAY_GROUP_BASE + dayKey, CleanupKind.DAY_PICK, list.minOf { it.item.takenAt }, list.maxOf { it.item.takenAt },
            list.map { CleanupMember(world.item(s, it), it.sharpness, it == best, false) }, list.sumOf { it.item.sizeBytes })
    }

    private fun anyGroup(s: FakeWorld.State, id: Long): CleanupGroup? =
        if (id >= DAY_GROUP_BASE) dayGroup(s, (id - DAY_GROUP_BASE).toInt())
        else (groupsOf(s, CleanupKind.SIMILAR_BURST) + groupsOf(s, CleanupKind.DUPLICATE)).firstOrNull { it.id == id }

    override suspend fun pickProgress(groupId: Long): PickProgress? = world.current.picks[groupId]

    override suspend fun savePick(groupId: Long, progress: PickProgress) = world.update { s -> s.copy(picks = s.picks + (groupId to progress)) }

    override suspend fun apply(groupId: Long, keep: Set<MediaRef>): ActionResult {
        val s = world.current
        val g = anyGroup(s, groupId) ?: return ActionResult.Failed(FailReason.NOT_FOUND)
        val discard = g.members.map { it.item.ref }.filterNot { it in keep }
        if (discard.isEmpty()) return ActionResult.Done
        world.update { it.copy(picks = it.picks - groupId) }
        return actions.trash(discard)
    }

    private companion object {
        const val DAY_GROUP_BASE = 2_000_000_000L
    }
}

@Singleton
class FakeAnalysisRepository @Inject constructor(private val world: FakeWorld) : AnalysisRepository {
    private val policy = MutableStateFlow(AnalysisPolicy.WHEN_CHARGING)

    override fun status(): Flow<AnalysisStatus> = combine(world.both, policy) { (s, sc), p ->
        val total = s.visible.count { world.accessible(s, it) }
        val analyzed = world.analyzedIds(s).size
        val backend = if (sc.model == ModelScenario.READY_SLOW_CPU) ComputeBackend.CPU else ComputeBackend.NPU
        fun status(state: AnalysisState, step: AnalysisStep?, reason: PauseReason?, charging: Boolean, eta: Long?, done: Boolean = false) =
            AnalysisStatus(state, analyzed, total, step, reason, backend, charging, eta, p, done)
        when {
            sc.access == AccessScenario.NONE -> status(AnalysisState.PAUSED, null, PauseReason.NO_PERMISSION, false, null)
            !world.modelReady() -> status(AnalysisState.PAUSED, null, PauseReason.MODEL_NOT_READY, false, null)
            p == AnalysisPolicy.PAUSED -> status(AnalysisState.PAUSED, null, PauseReason.USER, false, null)
            else -> when (sc.analysis) {
                AnalysisScenario.NOT_STARTED -> status(AnalysisState.PAUSED, null, PauseReason.WAITING_FOR_CHARGER, false, null)
                AnalysisScenario.RUNNING -> status(AnalysisState.RUNNING, AnalysisStep.EMBED, null, true, 25 * 60_000L)
                AnalysisScenario.PAUSED_THERMAL -> status(AnalysisState.PAUSED, null, PauseReason.THERMAL, true, null)
                AnalysisScenario.WAITING_FOR_CHARGER -> status(AnalysisState.PAUSED, null, PauseReason.WAITING_FOR_CHARGER, false, null)
                AnalysisScenario.PAUSED_USER -> status(AnalysisState.PAUSED, null, PauseReason.USER, false, null)
                AnalysisScenario.JUST_COMPLETED -> status(AnalysisState.IDLE, null, null, true, null, done = true)
                AnalysisScenario.DONE -> status(AnalysisState.IDLE, null, null, false, null)
            }
        }
    }.distinctUntilChanged()

    override suspend fun setPolicy(policy: AnalysisPolicy) {
        this.policy.value = policy
    }

    override suspend fun pause() = setPolicy(AnalysisPolicy.PAUSED)
    override suspend fun resume() = setPolicy(AnalysisPolicy.WHEN_CHARGING)
    override suspend fun analyzeAllNow() = setPolicy(AnalysisPolicy.ALL_NOW)

    override suspend fun acknowledgeCompletion() {
        world.scenarios.update { if (it.analysis == AnalysisScenario.JUST_COMPLETED) it.copy(analysis = AnalysisScenario.DONE) else it }
    }

    override suspend fun clearAll() {
        world.scenarios.update { it.copy(analysis = AnalysisScenario.NOT_STARTED) }
    }

    override suspend fun setFolderAnalyzed(bucketId: Long, analyzed: Boolean) = world.update { s ->
        s.copy(analysisExcludedFolders = if (analyzed) s.analysisExcludedFolders - bucketId else s.analysisExcludedFolders + bucketId)
    }
}

/**
 * 가짜 모델 크기의 한 출처(L-one-count): 받기 파일 합 = 매니페스트 받기 크기([DOWNLOAD_BYTES]),
 * 설치 크기([INSTALLED_BYTES]) = 저장 공간 화면의 모델 크기.
 */
object FakeModelSizes {
    val FILES: List<Pair<String, Long>> = listOf(
        "image_encoder.data.gz" to 88_000_000L, "text_encoder_body.data.gz" to 82_000_000L,
        "token_embed_i8.bin.gz" to 160_000_000L, "tokenizer.json.gz" to 9_000_000L, "ocr.tar.gz" to 31_000_000L,
    )
    val DOWNLOAD_BYTES: Long = FILES.sumOf { it.second }
    const val INSTALLED_BYTES: Long = 620L * 1_000_000

    /** 실제 묶음과 같은 꼴(2B-17). 해시는 [ModelSource.checksums] 글의 SHA-256 이다. */
    val SOURCE: ModelSource = run {
        val sums = FILES.sortedBy { it.first }.joinToString("") { (name, _) ->
            "${sha256(name.toByteArray())}  $name\n"
        }
        ModelSource(
            host = "github.com",
            redirectHosts = listOf("objects.githubusercontent.com", "release-assets.githubusercontent.com"),
            version = "models-v1",
            sha256 = sha256(sums.toByteArray()),
            checksums = sums,
        )
    }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/**
 * 모델 받기 흉내. 시나리오 값이 기본 상태이고, [start] 를 누르면 받기 → 확인 → 준비 → 완료를 실제처럼 흘린다
 * (약 6초). 진행 중 시나리오를 바꾸면 시나리오 값이 이긴다.
 */
@Singleton
class FakeModelRepository @Inject constructor(private val world: FakeWorld) : ModelRepository {
    private val simulated = MutableStateFlow<ModelState?>(null)

    private val total = FakeModelSizes.DOWNLOAD_BYTES

    private fun fromScenario(sc: ModelScenario): ModelState = when (sc) {
        ModelScenario.NOT_INSTALLED -> ModelState.NotInstalled
        ModelScenario.WAITING_FOR_WIFI -> ModelState.WaitingForWifi(0, total)
        ModelScenario.DOWNLOADING -> ModelState.Downloading((total * 0.38).toLong(), total, 6 * 60_000L, onMetered = false)
        ModelScenario.VERIFYING -> ModelState.Verifying(3, 8)
        ModelScenario.PREPARING -> ModelState.Preparing(2, 4)
        ModelScenario.READY -> ModelState.Ready(world.nowMs() - 86_400_000, "potoq-models-v1", mapOf("image" to ComputeBackend.NPU, "text" to ComputeBackend.NPU, "ocr" to ComputeBackend.NPU), "0f".repeat(32))
        ModelScenario.READY_SLOW_CPU -> ModelState.Ready(world.nowMs() - 86_400_000, "potoq-models-v1", mapOf("image" to ComputeBackend.CPU, "text" to ComputeBackend.CPU, "ocr" to ComputeBackend.CPU), "0f".repeat(32))
        ModelScenario.FAILED_NETWORK -> ModelState.Failed(ModelFailReason.NETWORK, (total * 0.52).toLong(), total)
        ModelScenario.FAILED_CORRUPTED -> ModelState.Failed(ModelFailReason.CORRUPTED, total, total)
        ModelScenario.PAUSED -> ModelState.Paused((total * 0.41).toLong(), total)
    }

    override fun state(): Flow<ModelState> = combine(world.scenarios.scenario, simulated) { sc, sim ->
        sim ?: fromScenario(sc.model)
    }.distinctUntilChanged()

    override suspend fun requirements(): ModelRequirements = ModelRequirements(total, FakeModelSizes.INSTALLED_BYTES, 38L shl 30, FakeModelSizes.SOURCE)

    override suspend fun start(allowMetered: Boolean): ActionResult {
        val current = state().first()
        if (current is ModelState.Ready || current is ModelState.Downloading) return ActionResult.Done
        if (!allowMetered) {
            simulated.value = ModelState.WaitingForWifi(0, total)
            return ActionResult.Done
        }
        for (i in 0..20) {
            simulated.value = ModelState.Downloading(total * i / 20, total, (20 - i) * 200L, onMetered = false)
            kotlinx.coroutines.delay(200)
        }
        for (i in 0..8) { simulated.value = ModelState.Verifying(i, 8); kotlinx.coroutines.delay(100) }
        for (i in 0..4) { simulated.value = ModelState.Preparing(i, 4); kotlinx.coroutines.delay(250) }
        simulated.value = null
        world.scenarios.update { it.copy(model = ModelScenario.READY) }
        return ActionResult.Done
    }

    override suspend fun cancel() {
        simulated.update {
            when {
                it is ModelState.Downloading && it.bytesDone > 0 -> ModelState.Paused(it.bytesDone, total)
                it is ModelState.Downloading || it is ModelState.WaitingForWifi -> ModelState.NotInstalled
                else -> it
            }
        }
    }

    override suspend fun redownload(allowMetered: Boolean): ActionResult {
        world.scenarios.update { it.copy(model = ModelScenario.NOT_INSTALLED) }
        return start(allowMetered)
    }
}

@Singleton
class FakeFeatureAvailability @Inject constructor(private val world: FakeWorld) : FeatureAvailability {
    override fun state(): Flow<Features> = world.both.map { (s, _) ->
        val total = s.visible.count { world.accessible(s, it) }
        val analyzed = world.analyzedIds(s).size
        val coverage = AnalysisCoverage(analyzed, total)
        val state = when {
            !world.modelReady() -> FeatureState.NEEDS_MODEL
            coverage.isComplete -> FeatureState.READY
            else -> FeatureState.PARTIAL
        }
        // 글자 인식은 의미 분석을 뒤따라간다(2.7): 범위를 조금 낮게.
        val ocrCoverage = AnalysisCoverage((analyzed * 0.8).toInt().coerceAtMost(analyzed), total)
        Features(state, state, state, state, state, coverage, if (coverage.isComplete) coverage else ocrCoverage)
    }.distinctUntilChanged()
}

@Singleton
class FakeNetworkLogRepository @Inject constructor(private val world: FakeWorld) : NetworkLogRepository {
    /** 받기가 실제로 보내는 헤더 모양(S2-44). */
    private fun sent(host: String) =
        listOf(SentHeader("Host", host), SentHeader("Connection", "Keep-Alive"), SentHeader("Accept-Encoding", "identity"), SentHeader("User-Agent", "Potoq/1.0"))

    /** 실제 기록과 같은 셈(2B-20): 보낸 바이트 = 요청 줄 + 헤더 + 빈 줄의 글자 수. 상세의 합이 개인정보 화면 숫자와 같다. */
    private fun entry(id: Long, ts: Long, host: String, path: String, received: Long, status: Int, result: NetworkResult, ms: Long): NetworkLogEntry {
        val line = "GET $path HTTP/1.1"
        val headers = sent(host)
        val bytes = (line.utf8() + 2) + headers.sumOf { it.name.utf8() + 2 + it.value.utf8() + 2 } + 2
        return NetworkLogEntry(id, ts, NetworkPurpose.MODEL_DOWNLOAD, host, path, received, bytes, status, result, ms, headers, "https://$host$path", line)
    }

    private fun String.utf8(): Long = toByteArray(Charsets.UTF_8).size.toLong()

    private fun entries(sc: FakeScenario): List<NetworkLogEntry> {
        val t = world.nowMs() - 86_400_000
        val files = FakeModelSizes.FILES
        return when (sc.model) {
            ModelScenario.NOT_INSTALLED, ModelScenario.WAITING_FOR_WIFI -> emptyList()
            ModelScenario.FAILED_NETWORK -> listOf(
                entry(1, t, "github.com", "/potoq/potoq/releases/download/models-v1/image_encoder.data.gz", 0, 302, NetworkResult.COMPLETED, 180),
                entry(2, t + 200, "release-assets.githubusercontent.com", "/github-production-release-asset/image_encoder.data.gz", 45_000_000, 200, NetworkResult.FAILED, 41_000),
            )
            else -> files.flatMapIndexed { i, (name, bytes) ->
                listOf(
                    entry(i * 2L + 1, t + i * 60_000L, "github.com", "/potoq/potoq/releases/download/models-v1/$name", 0, 302, NetworkResult.COMPLETED, 150),
                    entry(i * 2L + 2, t + i * 60_000L + 200, "release-assets.githubusercontent.com", "/github-production-release-asset/$name", bytes, 200, NetworkResult.COMPLETED, bytes / 25_000),
                )
            }.reversed()
        }
    }

    override fun entries(): Flow<List<NetworkLogEntry>> = world.scenarios.scenario.map { entries(it) }.distinctUntilChanged()
    override fun totalBytesSent(): Flow<Long> = entries().map { list -> list.sumOf { it.bytesSent } }
}

@Singleton
class FakeSettingsRepository @Inject constructor(private val world: FakeWorld) : SettingsRepository {
    private val state = MutableStateFlow(Settings())
    val current: Settings get() = state.value
    override fun settings(): Flow<Settings> = state
    override suspend fun update(transform: (Settings) -> Settings) {
        updateCounting(transform)
    }

    override suspend fun setSaveSearchHistory(on: Boolean): Int = updateCounting { it.copy(saveSearchHistory = on) }

    private fun updateCounting(transform: (Settings) -> Settings): Int {
        val old = state.value
        state.update(transform)
        // 최근 검색 저장을 끄면 저장된 기록도 지우고 지운 개수를 돌려준다(S2-41, 2B-14).
        if (!(old.saveSearchHistory && !state.value.saveSearchHistory)) return 0
        val n = world.current.history.size
        world.update { it.copy(history = emptyList()) }
        return n
    }
}

@Singleton
class FakeStorageRepository @Inject constructor(private val world: FakeWorld) : StorageRepository {
    private val thumbs = MutableStateFlow(184L * 1_000_000)

    override fun usage(): Flow<StorageUsage> = combine(world.both, thumbs) { (s, sc), t ->
        val ready = sc.model == ModelScenario.READY || sc.model == ModelScenario.READY_SLOW_CPU
        StorageUsage(
            analysisDataBytes = s.visible.size * 1_200L,
            thumbnailCacheBytes = t,
            modelBytes = if (ready) FakeModelSizes.INSTALLED_BYTES else 0,
            preparedCacheBytes = if (ready) 188L * 1_000_000 else 0,
            deviceFreeBytes = 38L shl 30,
            deviceTotalBytes = 256L shl 30,
        )
    }.distinctUntilChanged()

    override suspend fun clearThumbnailCache(): Long = thumbs.value.also { thumbs.value = 0 }
}

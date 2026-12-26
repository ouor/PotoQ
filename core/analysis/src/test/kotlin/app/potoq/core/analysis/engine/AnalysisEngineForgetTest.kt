package app.potoq.core.analysis.engine

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.model.ComputeBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * 내용이 바뀐 사진(크기·수정 시각): 모든 단계 forget 이 바뀐 id 도 받고, 그 뒤에 장부가 초기화된다.
 * 장소 위치 다시 읽기는 이 경로(QualityStage.forget → clearFeatures 가 geo_* 도 비움, 코어 A)에 기댄다.
 */
class AnalysisEngineForgetTest {
    private val events = mutableListOf<String>()

    private val ledger = proxy<AnalysisLedger> { name, args ->
        if (name == "reset") events += "reset ${(args[0] as Collection<*>).toList()}"
        Unit
    }
    private val decoder = proxy<MediaDecoder> { name, _ -> error("unexpected $name") }

    private fun stage(id: StageId) = object : AnalysisStage {
        override val id = id
        override val version = 1
        override val order = id.ordinal
        override val dependsOn = emptySet<StageId>()
        override fun decodeNeeds(media: PendingMedia): DecodeRequest? = null
        override suspend fun open(profile: PerformanceProfile) = StageReadiness.Ready(ComputeBackend.CPU)
        override suspend fun process(input: StageInput): StageOutcome = StageOutcome.NotApplicable
        override suspend fun forget(mediaIds: List<Long>) {
            events += "${id.name} $mediaIds"
        }
        override suspend fun close() = Unit
    }

    @Test
    fun modifiedIdsReachEveryStageBeforeLedgerReset() = runBlocking<Unit> {
        val engine = AnalysisEngine(linkedSetOf(stage(StageId.EMBED), stage(StageId.QUALITY)), emptySet(), ledger, decoder)
        engine.forget(removed = listOf(1L), modified = listOf(2L, 3L))
        assertEquals(listOf("EMBED [1, 2, 3]", "QUALITY [1, 2, 3]", "reset [2, 3]"), events)
    }

    @Test
    fun removedOnlyDoesNotResetLedger() = runBlocking<Unit> {
        val engine = AnalysisEngine(setOf(stage(StageId.QUALITY)), emptySet(), ledger, decoder)
        engine.forget(removed = listOf(1L), modified = emptyList())
        assertEquals(listOf("QUALITY [1]"), events)
    }

    /** 분석 제외 폴더: 모든 단계 forget, 장부 초기화 없음, 그 날짜의 정리 묶음 다시 계산. */
    @Test
    fun excludedIdsReachEveryStageThenPostBatch() = runBlocking<Unit> {
        val post = object : app.potoq.core.analysis.api.PostBatchStage {
            override val name = "groups"
            override suspend fun afterBatch(changedDayKeys: Set<Int>) {
                events += "post $changedDayKeys"
            }
        }
        val engine = AnalysisEngine(linkedSetOf(stage(StageId.EMBED), stage(StageId.OCR)), setOf(post), ledger, decoder)
        engine.forgetExcluded(listOf(4L, 5L), setOf(20261226))
        assertEquals(listOf("EMBED [4, 5]", "OCR [4, 5]", "post [20261226]"), events)
    }

    private inline fun <reified T> proxy(crossinline body: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, args -> body(m.name, args ?: emptyArray()) } as T
}

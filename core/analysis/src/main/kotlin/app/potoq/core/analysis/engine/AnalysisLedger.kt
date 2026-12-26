package app.potoq.core.analysis.engine

import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.StageId
import app.potoq.core.model.ComputeBackend
import kotlinx.coroutines.flow.Flow

/**
 * 분석 장부(`analysis` 테이블, 코어 C 소유 — ARCHITECTURE r3) 포트. 단계 결과는 여기 없다(각 단계 테이블).
 * Room 구현은 `:core:database` 의 `analysis` 패키지 DAO 로 만든다(DB v1 반영 후).
 *
 * 큐는 저장하지 않고 조회로 만든다(2.7): 버전이 현재보다 낮은 단계가 있는 사진, 실패 3회 미만.
 */
interface AnalysisLedger {
    /**
     * 다음 배치. 순서: [priorityIds](앱 열림 중 새로 들어온 것) → `sortKey ≥ recentFromSortKey`(최근 3개월) 내림차순
     * → 나머지 내림차순. [versions] 는 지금 돌릴 수 있는 단계와 그 현재 버전.
     */
    suspend fun nextBatch(
        versions: Map<StageId, Int>,
        recentFromSortKey: Long,
        priorityIds: Collection<Long>,
        limit: Int,
    ): List<LedgerItem>

    /** 배치 결과를 한 트랜잭션으로 기록. */
    suspend fun commit(records: List<StageRecord>)

    /** 사진이 바뀌었다: 단계 버전·실패 수를 0으로(다시 분석 대상). */
    suspend fun reset(mediaIds: Collection<Long>)

    /** 분석 범위: [embedVersion] 으로 의미 분석이 끝났거나 실패로 빠진 사진 수 / 전체(동영상 포함, 숨김·제외 폴더 빼고). */
    fun coverage(embedVersion: Int): Flow<LedgerCoverage>
}

/** [done] = 단계별 기록된 버전(없으면 0). */
data class LedgerItem(val media: PendingMedia, val done: Map<StageId, Int>, val failCount: Int)

data class LedgerCoverage(val analyzed: Int, val total: Int)

/**
 * 단계별 진행. [done] = 단계별 끝난 사진 수(현재 버전 기록 또는 실패로 빠짐), [failed] = 실패 3회로 빠진 사진,
 * [pending] = 큐에 남은 사진(0 이면 할 일 없음). 모두 분석 대상(제외 폴더 빼고) 안에서 센다.
 */
data class LedgerProgress(
    val total: Int,
    val failed: Int,
    val done: Map<StageId, Int>,
    val pending: Int,
) {
    fun doneOf(stage: StageId): Int = done[stage] ?: total

    companion object {
        val EMPTY = LedgerProgress(0, 0, emptyMap(), 0)
    }
}

data class StageRecord(val mediaId: Long, val stage: StageId, val version: Int, val result: RecordResult)

sealed interface RecordResult {
    data class Done(val backend: ComputeBackend) : RecordResult

    data object NotApplicable : RecordResult

    /**
     * 다시 해도 안 되는 실패. 실패 수 +1(3회면 큐에서 빠진다). 일시 실패는 기록하지 않는다.
     * [code] 는 `last_error` 에 남는 오류 코드만(예: "DECODE_UNSUPPORTED", "STAGE_OCR") — 경로·파일명 금지(r4).
     */
    data class Failed(val code: String) : RecordResult
}

package app.potoq.core.ml.runtime

import app.potoq.core.model.ComputeBackend

/**
 * SoC 별·모델 묶음별 실행 경로 선택(ARCHITECTURE 2.1 r2). NPU 로 정해도 판정(세션 생성 + 자가 시험)에 실패하면 CPU 로 간다.
 *
 * 허용 목록 = Hexagon v73 이상(SM8550 8 Gen 2, SM8650 8 Gen 3, SM8750 8 Elite, SM8850). 그 밖은 CPU 만.
 * QA 의 NPU/CPU Hit@10 차이가 1%p 를 넘으면 [overrides] 에 그 SoC 의 IMAGE 를 CPU 로 넣는다.
 */
data class RuntimePolicy(
    val npuSocs: Set<String> = DEFAULT_NPU_SOCS,
    val overrides: Map<String, Map<ModelFamily, ComputeBackend>> = emptyMap(),
) {
    fun preferred(socModel: String, family: ModelFamily): ComputeBackend {
        val soc = socModel.uppercase()
        if (npuSocs.none { soc.startsWith(it) }) return ComputeBackend.CPU
        return overrides.entries.firstOrNull { soc.startsWith(it.key) }?.value?.get(family) ?: ComputeBackend.NPU
    }

    companion object {
        val DEFAULT_NPU_SOCS = setOf("SM8550", "SM8650", "SM8750", "SM8850")
        val DEFAULT = RuntimePolicy()
    }
}

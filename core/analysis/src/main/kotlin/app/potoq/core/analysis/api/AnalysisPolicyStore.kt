package app.potoq.core.analysis.api

import app.potoq.core.model.AnalysisPolicy
import kotlinx.coroutines.flow.Flow

/**
 * 분석 조건 저장 포트(DOMAIN_API 7.9, r4). 구현은 `:core:data` 가 `SettingsStore` 로 한다
 * (`:core:analysis` → `:core:settings` 의존은 모듈 규칙상 금지).
 */
interface AnalysisPolicyStore {
    val policy: Flow<AnalysisPolicy>

    suspend fun set(policy: AnalysisPolicy)
}

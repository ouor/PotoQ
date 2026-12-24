package app.potoq.feature.cleanup

import app.potoq.core.domain.CleanupRepository
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.MediaRef
import kotlinx.coroutines.flow.Flow

/*
 * DOMAIN_API 7.2(r4) 모양으로 쓰는 얇은 이음. 코어 A 가 인터페이스에 넣으면 본문만 바꾼다.
 *  - summary(params)       : 지금은 summary() (기준일 90일 고정)
 *  - candidateRefs(kind, p): 지금은 화면에 불러온 항목만(전체 선택이 불러온 범위로 제한)
 */
internal fun CleanupRepository.summaryWith(@Suppress("UNUSED_PARAMETER") params: CandidateParams): Flow<CleanupSummary> = summary()

internal suspend fun CleanupRepository.candidateRefsOr(
    @Suppress("UNUSED_PARAMETER") kind: CleanupKind,
    @Suppress("UNUSED_PARAMETER") params: CandidateParams,
    loaded: List<MediaRef>,
): List<MediaRef> = loaded

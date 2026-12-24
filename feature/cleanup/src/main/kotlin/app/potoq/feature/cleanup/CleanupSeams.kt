package app.potoq.feature.cleanup

import app.potoq.core.domain.CleanupRepository
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.MediaRef
import kotlinx.coroutines.flow.Flow

/* DOMAIN_API 7.2(r4) 호출 지점. */
internal fun CleanupRepository.summaryWith(params: CandidateParams): Flow<CleanupSummary> = summary(params)

internal suspend fun CleanupRepository.candidateRefsOr(
    kind: CleanupKind,
    params: CandidateParams,
    @Suppress("UNUSED_PARAMETER") loaded: List<MediaRef>,
): List<MediaRef> = candidateRefs(kind, params)

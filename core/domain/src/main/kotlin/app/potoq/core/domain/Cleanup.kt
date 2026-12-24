package app.potoq.core.domain

import androidx.paging.PagingData
import app.potoq.core.model.ActionResult
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PickProgress
import kotlinx.coroutines.flow.Flow

/**
 * 정리 탭(SC-11), 고르기(SC-12), 비교(SC-06).
 * 즐겨찾기·보호 앨범 사진은 처음부터 빠진다(O-01). 어떤 정리도 자동으로 실행되지 않는다(O-10).
 */
interface CleanupRepository {
    /** 카드별 장수·용량. 분석이 진행되면 다시 방출. 첫 방출 200 ms 이내(미리 계산된 묶음 집계). */
    fun summary(): Flow<CleanupSummary>

    /** 묶음 목록(SIMILAR_BURST·DUPLICATE), 최근 것 먼저(O-02). 다른 종류면 IllegalArgumentException. */
    fun groups(kind: CleanupKind): Flow<PagingData<CleanupGroup>>

    /** "묶음 3/41" 이전/다음 이동용 id 목록(같은 순서). */
    fun groupIds(kind: CleanupKind): Flow<List<Long>>

    /** 묶음 하나. 사용자가 다 정리해 묶음이 사라지면 null. */
    fun group(id: Long): Flow<CleanupGroup?>

    /** 후보 목록(BLURRY·OLD_CAPTURE·LARGE_VIDEO). LARGE_VIDEO 는 용량 큰 순, 나머지는 최근순. */
    fun candidates(kind: CleanupKind, params: CandidateParams = CandidateParams()): Flow<PagingData<MediaItem>>

    /** 고르기 진행(O-04). 없으면 null. */
    suspend fun pickProgress(groupId: Long): PickProgress?

    suspend fun savePick(groupId: Long, progress: PickProgress)

    /**
     * 묶음에서 [keep] 을 빼고 나머지를 휴지통으로. 결과는 [MediaActions.trash] 와 같다
     * (NeedsUserConfirmation 이면 `MediaActions.complete` 로 마무리). 지우기 전 경고는 UI 가 먼저 받는다.
     */
    suspend fun apply(groupId: Long, keep: Set<MediaRef>): ActionResult
}

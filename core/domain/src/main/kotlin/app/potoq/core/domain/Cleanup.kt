package app.potoq.core.domain

import androidx.paging.PagingData
import app.potoq.core.model.ActionResult
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupReview
import app.potoq.core.model.ReviewApplied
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
    /**
     * 카드별 장수·용량. 분석이 진행되면 다시 방출. 첫 방출 200 ms 이내(미리 계산된 묶음 집계).
     * [params] 는 [candidates] 와 같은 값을 넘긴다(오래된 캡처 기준일 = `Settings.oldCaptureDays`).
     */
    fun summary(params: CandidateParams = CandidateParams()): Flow<CleanupSummary>

    /** 묶음 목록(SIMILAR_BURST·DUPLICATE), 최근 것 먼저(O-02). 다른 종류면 IllegalArgumentException. */
    fun groups(kind: CleanupKind): Flow<PagingData<CleanupGroup>>

    /**
     * 한 번에 검토(SC-12R, S2-10). SIMILAR_BURST·DUPLICATE 의 모든 묶음, [groups] 와 같은 순서, 분석이 진행되면 다시 방출.
     * 5천 장 라이브러리에서 첫 방출 1 s 이내. 다른 종류면 IllegalArgumentException.
     */
    fun review(kind: CleanupKind): Flow<CleanupReview>

    /**
     * 검토 화면의 [discard] 를 한 번에 휴지통으로(시스템 확인·되돌리기도 한 번). 지금 그 종류의 묶음 구성원이 아닌 것
     * (그 사이 즐겨찾기·삭제 방지가 됐거나 이미 지워진 사진)은 조용히 뺀다. 결과는 [MediaActions.trash] 와 같다.
     */
    suspend fun applyReview(kind: CleanupKind, discard: Collection<MediaRef>): ActionResult = trashReview(kind, discard).result

    /**
     * [applyReview] 와 같고, 걸러진 뒤 실제로 휴지통에 보낸 사진([ReviewApplied.trashed])도 돌려준다(아키텍처 리뷰 c2).
     * NeedsUserConfirmation 이면 trashed 는 확인 뒤 보낼 사진. 아무것도 없으면 Done + 빈 목록.
     */
    suspend fun trashReview(kind: CleanupKind, discard: Collection<MediaRef>): ReviewApplied

    /** "묶음 3/41" 이전/다음 이동용 id 목록(같은 순서). */
    fun groupIds(kind: CleanupKind): Flow<List<Long>>

    /** 묶음 하나. 사용자가 다 정리해 묶음이 사라지면 null. */
    fun group(id: Long): Flow<CleanupGroup?>

    /** 후보 목록(BLURRY·OLD_CAPTURE·LARGE_VIDEO). LARGE_VIDEO 는 용량 큰 순, 나머지는 최근순. */
    fun candidates(kind: CleanupKind, params: CandidateParams = CandidateParams()): Flow<PagingData<MediaItem>>

    /** [candidates] 와 같은 순서의 전체 ref. "전부 선택" 후 휴지통으로 보낼 때. */
    suspend fun candidateRefs(kind: CleanupKind, params: CandidateParams = CandidateParams()): List<MediaRef>

    /**
     * 그 날 사진(즐겨찾기·보호 제외, 동영상 제외)으로 고르기 묶음을 만들거나 다시 맞추고 id 를 돌려준다.
     * 같은 날은 같은 id(진행 기억 유지). 이후 group(id)·pickProgress·savePick·apply 를 그대로 쓴다.
     * groups()/groupIds() 목록에는 나오지 않는다. 사진이 2장 미만이면 null.
     */
    suspend fun dayPickGroup(dayKey: Int): Long?

    /** 고르기 진행(O-04). 없으면 null. */
    suspend fun pickProgress(groupId: Long): PickProgress?

    suspend fun savePick(groupId: Long, progress: PickProgress)

    /**
     * 묶음에서 [keep] 을 빼고 나머지를 휴지통으로. 결과는 [MediaActions.trash] 와 같다
     * (NeedsUserConfirmation 이면 `MediaActions.complete` 로 마무리). 지우기 전 경고는 UI 가 먼저 받는다.
     */
    suspend fun apply(groupId: Long, keep: Set<MediaRef>): ActionResult
}

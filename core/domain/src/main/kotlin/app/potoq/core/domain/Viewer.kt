package app.potoq.core.domain

import androidx.paging.PagingData
import app.potoq.core.model.ActionResult
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.SentRecord
import app.potoq.core.model.ViewerContext
import kotlinx.coroutines.flow.Flow

/** 뷰어(SC-02)와 정보 패널(L-17). */
interface ViewerRepository {
    /**
     * 좌우로 넘길 목록. [ViewerContext.Foreign] 이면 빈 목록(UI 가 uri 를 직접 연다).
     * 목록이 바뀌면(지움 등) 새 PagingData 를 방출한다. 뷰어 열기 200 ms 목표(N-05)의 데이터 부분: 50 ms 이내.
     */
    fun pagerSource(context: ViewerContext): Flow<PagingData<MediaItem>>

    /**
     * 이 목록 안의 한 장(뷰어 막대·제목용). [ViewerContext.Trash] 면 휴지통 사진을, 그 밖에는 라이브러리에 보이는 사진을
     * 돌려준다(`LibraryRepository.item` 과 같음). 목록에서 빠지면 null. 즐겨찾기 등 변경 시 다시 방출.
     */
    fun item(context: ViewerContext, ref: MediaRef): Flow<MediaItem?>

    /** [ViewerContext.start] 의 목록 안 위치. 없으면 0. */
    suspend fun startIndex(context: ViewerContext): Int

    /**
     * 외부 앱이 연 uri(L-13 `ACTION_VIEW`)를 해석한다. MediaStore 사진이면 같은 폴더 [ViewerContext.Timeline],
     * 아니면 [ViewerContext.Foreign]. 권한 없는 uri 도 Foreign 으로 돌려준다(예외 없음).
     */
    suspend fun resolveExternal(uri: String, mime: String?): ViewerContext

    /** 인식된 글자(뷰어 "글자" 버튼). 글자가 없거나 아직 인식 전이면 null. */
    suspend fun textBlocks(ref: MediaRef): OcrBlocks?

    /** 움직이는 사진의 동영상 구간(V-06). 움직이는 사진이 아니거나 읽을 수 없으면 null. 아직 판별 전이면 이때 판별한다. */
    suspend fun motionVideo(ref: MediaRef): MotionVideo?

    /** 메모(L-18). 없으면 null. */
    fun memo(ref: MediaRef): Flow<String?>

    /** 메모 저장. 빈 문자열이나 null 이면 삭제. 200자 초과면 Failed(INVALID_INPUT). 앱 안에만 저장(파일 불변). */
    suspend fun setMemo(ref: MediaRef, text: String?): ActionResult

    /** 보낸 기록(B-06), 최근순. */
    fun sentRecords(ref: MediaRef): Flow<List<SentRecord>>

    /** 보낸 기록 한 줄 지우기(B-06 "개별 기록 지우기"). */
    suspend fun deleteSentRecord(id: Long)
}

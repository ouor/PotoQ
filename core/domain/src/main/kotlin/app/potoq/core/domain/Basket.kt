package app.potoq.core.domain

import app.potoq.core.model.ActionResult
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PdfFile
import app.potoq.core.model.PdfProgress
import app.potoq.core.model.SentEvent
import app.potoq.core.model.ShareSession
import app.potoq.core.model.ShareTarget
import kotlinx.coroutines.flow.Flow

/**
 * 바구니(SC-10, B-01~B-07)와 공유. 바구니는 앱을 껐다 켜도 유지된다.
 * 공유는 바구니·선택 막대 공통이라 여기 둔다(`ShareUseCase`).
 */
interface BasketRepository {
    /** 담긴 순서대로. 지워진 사진은 자동으로 빠진다. 바구니 막대 "바구니 7장" 은 이 목록 크기. */
    fun basket(): Flow<List<MediaItem>>

    /** 이미 담긴 사진은 무시(순서 유지), 새 사진은 끝에. */
    suspend fun add(refs: Collection<MediaRef>)

    suspend fun remove(refs: Collection<MediaRef>)

    /** 끌어서 순서 바꾸기(B-02). 범위 밖이면 IllegalArgumentException. */
    suspend fun move(from: Int, to: Int)

    suspend fun clear()

    /** 바구니 내용을 내 앨범으로(B-07). 새 앨범 id. */
    suspend fun saveAsAlbum(name: String): Long

    /**
     * 공유 준비(B-03, B-04). [stripLocation] 이면 위치 정보를 뺀 임시 사본을 만든다(사진 수에 비례, 장당 50 ms 이내).
     * [target] 이 있으면 선택기 없이 그 앱으로 바로 여는 요청(최근 보낸 앱 바로가기).
     */
    suspend fun prepareShare(refs: List<MediaRef>, stripLocation: Boolean, target: ShareTarget? = null): ShareSession

    /** 선택기 경로의 보냄 기록은 코어가 직접 남기고 여기로 알린다. 재생 없음(놓친 이벤트는 보냄 표시로 확인). */
    fun sentEvents(): Flow<SentEvent>

    /** 보냄 표시(B-06)와 최근 보낸 앱 갱신. target 지정(바로가기) 경로에서만 UI 가 부른다. 같은 세션은 한 번만 기록. */
    suspend fun recordSent(session: ShareSession, target: ShareTarget)

    /** "최근 보낸 앱" 바로가기 최대 3개(B-03). */
    fun recentTargets(): Flow<List<ShareTarget>>

    /**
     * 바구니 순서대로 PDF(B-05). A4, 장당 한 페이지, 긴 변 최대 2,000 px.
     * 진행은 [onProgress](호출 스레드 보장 없음). 성능: 60장 10 s 이내. 바구니가 비면 IllegalStateException.
     */
    suspend fun buildPdf(name: String, onProgress: (PdfProgress) -> Unit = {}): PdfFile

    /** Download 폴더에 저장(MediaStore Downloads). */
    suspend fun savePdfToDownloads(pdf: PdfFile): ActionResult

    /** 만든 PDF 공유. */
    suspend fun sharePdf(pdf: PdfFile): ShareSession
}

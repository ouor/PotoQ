package app.potoq.core.model

/** 공유 대상 앱(B-03 "최근 보낸 앱" 바로가기, B-06 보냄 기록). */
data class ShareTarget(val packageName: String, val label: String)

/** 선택기에서 앱을 고른 순간(실제 전송 완료는 알 수 없다 — 시스템이 주는 신호가 이것뿐). */
data class SentEvent(val sessionId: Long, val target: ShareTarget, val count: Int)

/**
 * 공유 준비 결과. UI 는 [request](시스템 공유 선택기)를 띄우고, 사용자가 고른 앱을
 * `BasketRepository.recordSent(session, target)` 로 알려 보냄 표시를 남긴다.
 * [stripLocation] 이면 위치 정보를 뺀 임시 사본을 보낸다(원본 불변, 보낸 뒤 삭제).
 */
data class ShareSession(
    val id: Long,
    val refs: List<MediaRef>,
    val stripLocation: Boolean,
    val request: PlatformRequest,
)

/**
 * 만든 PDF(B-05). 앱 캐시에 있고 저장·공유 후 지워진다.
 * @property id 저장·공유 호출에 다시 넘기는 값.
 */
data class PdfFile(val id: String, val displayName: String, val pageCount: Int, val sizeBytes: Long)

/** PDF 진행률(B-05, 60장 10초 이내). */
data class PdfProgress(val done: Int, val total: Int)

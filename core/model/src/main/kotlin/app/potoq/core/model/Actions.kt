package app.potoq.core.model

/**
 * 플랫폼이 사용자 확인을 받아야 하는 요청(휴지통·즐겨찾기·삭제 시스템 대화상자, 공유 선택기 등).
 *
 * 도메인은 Android 타입을 모르므로 [handle] 은 불투명 값이다. Android 에서는
 * `android.content.IntentSender`(MediaStore 쓰기 요청) 또는 `android.content.Intent`(공유 선택기)이며,
 * UI 는 `:core:ui` 의 실행 도우미로 띄운다. 도메인 코드에서 [handle] 을 꺼내 쓰지 않는다.
 */
class PlatformRequest(val handle: Any) {
    override fun toString(): String = "PlatformRequest(${handle::class.simpleName})"
}

/** 실패 사유. 화면 문구는 UI 가 이 값으로 만든다(5.1: 도메인은 문자열을 돌려주지 않는다). */
enum class FailReason {
    /** 대상 사진이 이미 없다(다른 앱에서 삭제 등). */
    NOT_FOUND,
    PERMISSION_DENIED,
    /** 사용자가 시스템 대화상자에서 거절했다. */
    USER_CANCELLED,
    STORAGE_FULL,
    IO_ERROR,
    /** 이 기기·형식에서 지원하지 않는다. */
    UNSUPPORTED,
    /** 분석 파일(모델)이 아직 없다. */
    MODEL_NOT_READY,
    /** 입력이 규칙을 어겼다(예: 메모 200자 초과, 빈 앨범 이름). */
    INVALID_INPUT,
    UNKNOWN,
}

/**
 * 일회성 동작 결과(5.1).
 * - [Done]: 끝났다. 관련 Flow 가 곧 새 값을 방출한다.
 * - [NeedsUserConfirmation]: UI 가 [request] 를 띄우고 결과를 `complete(token, granted)` 로 돌려줘야 끝난다.
 * - [Failed]: 아무것도 바뀌지 않았다.
 */
sealed interface ActionResult {
    data object Done : ActionResult
    data class NeedsUserConfirmation(val request: PlatformRequest, val token: Long) : ActionResult
    data class Failed(val reason: FailReason) : ActionResult
}

/**
 * 지우기 전 경고(O-09, A-09). [flagged] 를 빼고 진행하는 선택지에 쓴다.
 *
 * @property protectedAlbumIds 걸린 보호 앨범(이름은 UI 가 [AlbumId] 로 조회해 만든다).
 */
data class DeletionWarnings(
    val total: Int,
    val favoriteCount: Int,
    val inUserAlbumCount: Int,
    val protectedCount: Int,
    val protectedAlbumIds: List<AlbumId>,
    val flagged: Set<MediaRef>,
) {
    val hasWarnings: Boolean get() = flagged.isNotEmpty()

    companion object {
        fun none(total: Int) = DeletionWarnings(total, 0, 0, 0, emptyList(), emptySet())
    }
}

/** 휴지통에 있는 사진. [expiresAt] 지나면 시스템이 영구 삭제한다(L-10, 30일). */
data class TrashedItem(val item: MediaItem, val expiresAt: Long, val daysLeft: Int)

data class TrashSummary(val count: Int, val totalBytes: Long) {
    companion object {
        val EMPTY = TrashSummary(0, 0)
    }
}

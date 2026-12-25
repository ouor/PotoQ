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

/** 경고에 붙는 앨범(S2-12). [isProtected] 면 삭제 방지 앨범·폴더, 아니면 내 앨범. 이름은 사용자가 붙인 그대로(폴더는 폴더 이름). */
data class WarnedAlbum(val id: AlbumId, val name: String, val isProtected: Boolean)

/** 경고 시트의 한 장: 즐겨찾기인지, 삭제 방지인지, 들어 있는 내 앨범·보호 앨범. */
data class FlaggedPhoto(val ref: MediaRef, val isFavorite: Boolean, val isProtected: Boolean, val albums: List<WarnedAlbum>)

/**
 * RAW+JPEG 짝(2B-18): 지우려는 [ref] 와 같은 폴더·같은 이름(확장자 뺀)·같은 촬영 시각(1초 안)의 [pair] 가 지우기 목록 밖에 있다.
 * [pairIsRaw] 면 짝이 RAW(지우려는 쪽이 JPEG·HEIC). 시트의 [짝도 같이 휴지통으로] 는 [pair] 들을 더해 지운다.
 */
data class RawPair(val ref: MediaRef, val pair: MediaRef, val pairIsRaw: Boolean)

/**
 * 지우기 전 경고(O-09, A-09). [flagged] 를 빼고 진행하는 선택지에 쓴다.
 *
 * @property protectedAlbumIds 걸린 보호 앨범(이름은 UI 가 [AlbumId] 로 조회해 만든다).
 * @property photos 걸린 사진 한 장씩(S2-12): 썸네일 + 이유 + 앨범 이름. 한 사진이 여러 이유·앨범에 걸려도 한 번만, [flagged] 와 같은 사진.
 *   머리 숫자는 [flaggedCount](사진 수)를 쓴다. 이유별 수(favoriteCount 등)는 겹칠 수 있다.
 * @property rawPairs 지우기 목록 밖에 남는 RAW+JPEG 짝(2B-18). 경고가 아니라 선택지라 [hasWarnings] 에 들지 않는다.
 */
data class DeletionWarnings(
    val total: Int,
    val favoriteCount: Int,
    val inUserAlbumCount: Int,
    val protectedCount: Int,
    val protectedAlbumIds: List<AlbumId>,
    val flagged: Set<MediaRef>,
    val photos: List<FlaggedPhoto> = emptyList(),
    val rawPairs: List<RawPair> = emptyList(),
) {
    val hasWarnings: Boolean get() = flagged.isNotEmpty()
    val hasRawPairs: Boolean get() = rawPairs.isNotEmpty()
    val flaggedCount: Int get() = flagged.size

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

package app.potoq.core.model

import kotlinx.serialization.Serializable

/** 이미지/동영상. MediaStore `media_type` 1/3 에 대응한다. */
@Serializable
enum class MediaKind { IMAGE, VIDEO }

/**
 * 사진 한 장을 가리키는 값. Android `Uri` 대신 도메인 API에 쓴다(ARCHITECTURE 3.2 규칙 2).
 *
 * @property id MediaStore `_id`. 앱 안 사용자 데이터(앨범·메모)는 이 값 + `media_sig` 로 연결된다(4.1).
 * @property kind content URI(images/video 컬렉션)를 만들 때 필요하다.
 */
@Serializable
data class MediaRef(val id: Long, val kind: MediaKind)

/** 출처(경로 규칙으로 판정, 4.2 `media.source`). 조건 칩 S-05 "출처". */
@Serializable
enum class MediaSource { CAMERA, KAKAO, SCREENSHOT, DOWNLOAD, OTHER }

/** 모션 포토 형식(2.6). 뷰어 "모션" 버튼 표시 근거. */
enum class MotionKind { NONE, JPEG_XMP, HEIC_SEFD }

/**
 * 움직이는 사진 안 동영상 구간(V-06). 원본 content uri 의 [offset] 바이트부터 [length] 바이트가 [mime] 동영상이다.
 * 뷰어는 이 구간만 읽는 로컬 DataSource 로 재생한다(파일 복사·추출 없음).
 */
data class MotionVideo(val offset: Long, val length: Long, val mime: String = "video/mp4")

/**
 * 그리드·목록·뷰어가 쓰는 사진 요약. 목록마다 수만 개가 만들어지므로 가볍게 유지한다.
 *
 * @property takenAt 찍은 시각(없으면 추가된 시각), epoch ms UTC. 정렬 키.
 * @property dayKey 로컬 시간대 `yyyyMMdd` 정수(예: 20261225). 날짜 머리글·묶음 기준.
 * @property durationMs 동영상 길이. 사진이면 null.
 * @property isSent 바구니·공유로 보낸 기록이 있는지(B-06 썸네일 표시). 사진 탭은 표시하지 않는다.
 */
data class MediaItem(
    val ref: MediaRef,
    val takenAt: Long,
    val dayKey: Int,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long?,
    val isFavorite: Boolean,
    val source: MediaSource,
    val mime: String,
    val motion: MotionKind = MotionKind.NONE,
    val isSent: Boolean = false,
) {
    val kind: MediaKind get() = ref.kind
    val pixels: Long get() = width.toLong() * height
}

/**
 * 정보 패널(L-17)용 상세. 한 장을 열 때만 조회한다.
 *
 * @property folderName 폴더(버킷) 이름. 예: "Camera", "KakaoTalk".
 * @property hasLocation 위치 정보 유무(미러 기준).
 * 촬영 정보(S2-50): 이미지 EXIF 를 기기 안에서만 읽는다. 없는 값은 null 이고 UI 는 그 행을 그리지 않는다. 동영상은 모두 null.
 * @property exposureTimeS 셔터 시간(초). 예: 0.004 = 1/250.
 * @property latitude 원본 EXIF 좌표(S2-53 지도 앱 열기). ACCESS_MEDIA_LOCATION 이 없거나 위치가 없으면 null.
 */
data class MediaDetails(
    val item: MediaItem,
    val displayName: String,
    val folderName: String,
    val relativePath: String,
    val dateModified: Long,
    val hasLocation: Boolean,
    val screenshotApp: String? = null,
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLengthMm: Float? = null,
    val focalLength35mm: Int? = null,
    val fNumber: Float? = null,
    val exposureTimeS: Double? = null,
    val iso: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** 사진 접근 권한 수준(2.6 권한). */
enum class AccessLevel {
    /** 권한 없음: 권한 요청 카드만 보인다. */
    NONE,

    /** 사용자가 고른 사진만(READ_MEDIA_VISUAL_USER_SELECTED). 앱이 다시 보일 때마다 범위가 바뀔 수 있다. */
    PARTIAL,

    /** 모든 사진. */
    FULL,
}

/** 여러 장을 화면 키 문자열로(SimilarKey, CompareKey). */
object MediaRefs {
    private val serializer = kotlinx.serialization.builtins.ListSerializer(MediaRef.serializer())

    fun encode(refs: List<MediaRef>): String = ModelJson.encodeToString(serializer, refs)

    fun decode(text: String): List<MediaRef> = ModelJson.decodeFromString(serializer, text)
}

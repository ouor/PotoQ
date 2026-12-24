package app.potoq.core.media.boundary

import android.graphics.Bitmap
import app.potoq.core.model.MediaRef

/*
 * 경계 인터페이스 MediaDecoder (코어 B → 코어 A). ARCHITECTURE 7장 "경계 인터페이스", 2.5, 2.6, 2.7.
 *
 * - 구현: 코어 B `:core:media`(MediaStore/ImageDecoder/MediaMetadataRetriever, EXIF 회전 적용).
 * - 사용: `:core:analysis` 의 분석 단계(코어 A), `:core:data` 의 밖에서 받은 사진 검색(R-04).
 * - 이 파일을 바꾸려면 코어 A·B 합의 + 아키텍트 확인.
 */

/**
 * 한 번 디코딩으로 만들 출력. 분석 엔진(코어 C)이 그 사진에 돌릴 단계들의 요구를 합쳐 한 번만 부른다.
 *
 * @property embed true 면 [DecodedImage.embed] 를 만든다: 정확히 224×224 ARGB_8888, 비율 무시 직접 축소(자르기 없음),
 *   bilinear — SiglipImageProcessor 와 같은 규칙(spikes/RESULTS.md 1장). 소프트웨어 비트맵(픽셀을 읽을 수 있어야 함).
 * @property detailMaxSide null 이 아니면 [DecodedImage.detail] 을 만든다: 비율 유지, 긴 변 ≤ 값(작은 원본은 확대하지 않음),
 *   ARGB_8888 소프트웨어 비트맵. OCR(960), 선명도·지각 해시 계산에 쓴다.
 */
data class DecodeRequest(
    val embed: Boolean = true,
    val detailMaxSide: Int? = null,
) {
    init {
        require(embed || detailMaxSide != null) { "만들 출력이 없다" }
        require(detailMaxSide == null || detailMaxSide in 64..4096)
    }
}

/**
 * 디코딩 결과. 비트맵은 호출한 쪽이 소유하며 다 쓰면 [close] 로 반납한다(`use {}` 권장).
 * 회전(EXIF orientation)은 이미 적용돼 있다.
 *
 * @property sourceWidth 회전 적용 후 원본 너비(화소 수 비교 R-02, 중복 판정에 쓴다).
 */
class DecodedImage(
    val embed: Bitmap?,
    val detail: Bitmap?,
    val sourceWidth: Int,
    val sourceHeight: Int,
) : AutoCloseable {
    override fun close() {
        embed?.recycle()
        if (detail !== embed) detail?.recycle()
    }
}

/** 동영상 대표 장면 하나(2.6: 10%·50%·90%). [image] 는 [DecodeRequest] 규칙대로 만든다. */
class VideoFrame(val index: Int, val timeMs: Long, val image: DecodedImage) : AutoCloseable {
    override fun close() = image.close()
}

/** 사진 메타데이터 중 분석 단계에서 읽는 것(원본 EXIF, `setRequireOriginal`). */
data class GeoPoint(val latE7: Int, val lonE7: Int)

sealed interface DecodeResult<out T> {
    data class Ok<T>(val value: T) : DecodeResult<T>

    /**
     * @property retryable true = 일시 오류(IO 경합 등)라 다음 배치에서 다시 시도해도 된다.
     *   false = 형식 미지원·손상 등 다시 해도 같은 결과(분석 엔진은 `failed` 로 건너뛴다).
     */
    data class Failed(val reason: DecodeFailure, val retryable: Boolean, val detail: String? = null) : DecodeResult<Nothing>
}

enum class DecodeFailure {
    /** MediaStore 에서 사라졌다(지워짐·휴지통). */
    NOT_FOUND,

    /** 권한이 없다(부분 접근에서 빠짐 등). */
    NO_PERMISSION,

    /** 형식 미지원·손상. */
    UNSUPPORTED,

    /** 읽기 오류. */
    IO,

    /** 메모리 부족(아주 큰 원본). 분석 엔진은 더 작은 요청으로 1회 재시도할 수 있다. */
    OUT_OF_MEMORY,
}

interface MediaDecoder {
    /**
     * 사진(이미지) 한 장 디코딩. 동영상 ref 를 주면 대표 장면 1장(50%)으로 대신한다.
     *
     * 스레드: main-safe. 구현은 분석 전용 고정 디코딩 풀(4스레드, 3.3)에서 돌고, 앱이 보일 때는 1스레드로 줄인다
     * (그리드 썸네일 디코딩과 경쟁하지 않게). 취소(코루틴 cancel)를 지켜야 한다.
     * 성능 목표: 12MP JPEG 기준 embed 만 60 ms 이하(1스레드, 실측 54.6 ms), embed+detail(960) 90 ms 이하.
     */
    suspend fun decode(ref: MediaRef, request: DecodeRequest): DecodeResult<DecodedImage>

    /**
     * 동영상 대표 장면. [positions] 는 길이 대비 비율(기본 10%·50%·90%). 일부 장면만 실패하면 성공한 것만 돌려준다.
     * 전부 실패하면 MediaStore 썸네일 1장을 index 0 으로 돌려준다(2.6). 그것도 안 되면 [DecodeResult.Failed].
     */
    suspend fun decodeVideoFrames(
        ref: MediaRef,
        request: DecodeRequest,
        positions: List<Float> = listOf(0.1f, 0.5f, 0.9f),
    ): DecodeResult<List<VideoFrame>>

    /**
     * 앱 밖에서 받은 사진(공유 `ACTION_SEND`, R-04)을 메모리에서만 디코딩한다. 파일로 저장하지 않는다.
     * [uri] 는 받은 content URI 문자열(권한은 호출 시점에 유효해야 한다).
     */
    suspend fun decodeExternal(uri: String, request: DecodeRequest): DecodeResult<DecodedImage>

    /** 원본 EXIF 위치(ACCESS_MEDIA_LOCATION). 위치 없음 = Ok(null). 이미지 전용, 동영상은 Ok(null). */
    suspend fun readLocation(ref: MediaRef): DecodeResult<GeoPoint?>
}

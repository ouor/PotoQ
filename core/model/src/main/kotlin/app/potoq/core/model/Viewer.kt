package app.potoq.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 뷰어가 좌우로 넘길 목록과 시작 사진(SC-02). 화면 키에는 [encode] 문자열로 넣는다.
 * 목록 순서는 진입한 화면과 같다(타임라인 = 최신순, 검색 = 결과 순서 등).
 */
@Serializable
sealed interface ViewerContext {
    val start: MediaRef?

    /** 사진 탭·앨범 그리드. */
    @Serializable
    @SerialName("timeline")
    data class Timeline(val filter: MediaFilter, override val start: MediaRef) : ViewerContext

    /** 검색 결과(묶음 순서 그대로, "그 밖의 결과" 포함). */
    @Serializable
    @SerialName("search")
    data class Search(val query: SearchQuery, override val start: MediaRef) : ViewerContext

    /** 정해진 목록(비슷한 사진, 바구니, 정리 묶음, 비교). */
    @Serializable
    @SerialName("refs")
    data class Refs(val refs: List<MediaRef>, override val start: MediaRef) : ViewerContext

    /** 휴지통. */
    @Serializable
    @SerialName("trash")
    data class Trash(override val start: MediaRef) : ViewerContext

    /**
     * 다른 앱이 연 파일(L-13) 중 MediaStore 로 확인되지 않는 것(file://, 다른 앱 provider).
     * 넘기기 없이 그 한 장만 보여준다. UI 는 [uri] 를 그대로 연다.
     */
    @Serializable
    @SerialName("foreign")
    data class Foreign(val uri: String, val mime: String?) : ViewerContext {
        override val start: MediaRef? get() = null
    }

    fun encode(): String = ModelJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String): ViewerContext = ModelJson.decodeFromString(serializer(), text)
    }
}

/**
 * 사진 속 글자(S-02, 뷰어 "글자" 표시). 좌표는 원본 이미지 크기 기준 0..1 정규화.
 * [quad] = 시계 방향 네 꼭짓점 x0,y0,x1,y1,x2,y2,x3,y3 (기울어진 줄 지원).
 */
data class OcrLine(val text: String, val quad: FloatArray) {
    init {
        require(quad.size == 8) { "quad must have 8 values" }
    }

    override fun equals(other: Any?) = other is OcrLine && text == other.text && quad.contentEquals(other.quad)
    override fun hashCode() = 31 * text.hashCode() + quad.contentHashCode()
}

data class OcrBlocks(val ref: MediaRef, val lines: List<OcrLine>) {
    val fullText: String get() = lines.joinToString("\n") { it.text }
}

/** 보낸 기록(B-06). 화면 문구 "보냄: 카카오톡, 12월 3일" 은 UI 가 만든다. */
data class SentRecord(
    val id: Long,
    val ref: MediaRef,
    val targetPackage: String,
    val targetLabel: String,
    val sentAt: Long,
)

/**
 * 다른 앱이 VIEW 로 넘긴 사진(content uri)의 이미지 모델. 뷰어는 `AsyncImage(model = ForeignImage(uri))` 만 쓰고,
 * `:core:media` 가 시간·크기 한도 안에서 읽는다(보안 리뷰 c2 #2). 우리 MediaStore 사진에는 쓰지 않는다.
 */
data class ForeignImage(val uri: String)

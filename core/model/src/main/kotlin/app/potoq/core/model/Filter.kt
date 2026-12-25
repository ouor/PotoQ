package app.potoq.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 반열림 구간 [startMs, endMsExclusive), epoch ms UTC. 로컬 날짜 경계는 만드는 쪽이 계산한다. */
@Serializable
data class DateRange(val startMs: Long, val endMsExclusive: Long) {
    init {
        require(startMs < endMsExclusive) { "empty range" }
    }

    operator fun contains(epochMs: Long): Boolean = epochMs >= startMs && epochMs < endMsExclusive
}

/**
 * 조건 칩 "종류"(S-05, S2-07 7개). 스크린샷은 출처, 나머지 넷은 자동 분류([Category])에서 계산된다.
 * 분류 칩은 같은 이름의 자동 분류 앨범과 같은 사진이 나온다. 순서 = 화면 순서.
 */
@Serializable
enum class KindChip(val category: Category? = null) {
    PHOTO, VIDEO, SCREENSHOT,
    RECEIPT_DOCUMENT(Category.RECEIPT_DOCUMENT),
    SLIDE_NOTE(Category.SLIDE_NOTE),
    CHAT_CAPTURE(Category.CHAT_CAPTURE),
    SHOPPING_CAPTURE(Category.SHOPPING_CAPTURE),
}

/** 조건 칩 "보냄 여부"(S-12). */
@Serializable
enum class SentFilter { ANY, NOT_SENT, SENT }

/** 자동 분류 5개(A-03). */
@Serializable
enum class Category { RECEIPT_DOCUMENT, SLIDE_NOTE, CHAT_CAPTURE, SHOPPING_CAPTURE, OTHER_SCREENSHOT }

/** 저장되지 않는 기본 앨범(A-11). */
@Serializable
enum class BasicAlbum { FAVORITES, VIDEOS, RECENT, ARCHIVE }

/**
 * 앨범 식별자. 저장된 앨범(내 앨범·자동·장소·분류, DB `album.id`)과 저장되지 않는 앨범(폴더·기본)을 함께 가리킨다.
 * 화면 키에는 [encode] 문자열로 넣는다.
 */
@Serializable
sealed interface AlbumId {
    /** DB `album` 행: USER, SMART, PLACE, CATEGORY. */
    @Serializable
    @SerialName("stored")
    data class Stored(val id: Long) : AlbumId

    /** 기기 폴더(MediaStore BUCKET_ID). */
    @Serializable
    @SerialName("folder")
    data class Folder(val bucketId: Long) : AlbumId

    @Serializable
    @SerialName("basic")
    data class Basic(val kind: BasicAlbum) : AlbumId

    fun encode(): String = ModelJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String): AlbumId = ModelJson.decodeFromString(serializer(), text)
    }
}

/**
 * 사진 목록 조건. 사진 탭(전체/사진만), 앨범 안 조건, 검색 조건 칩이 모두 이 타입이다.
 *
 * - [period] 기간, [kinds]·[sources] 는 비어 있으면 "전부". 여러 개면 OR.
 * - [album] 이 있으면 그 앨범 안에서만(A-07).
 * - [includeArchived] 보관한 사진 포함 여부. 사진 탭은 false, 검색·앨범은 true 가 기본(L-16).
 * - [photosOnly] L-15 "사진만": 스크린샷과 영수증·서류 분류를 숨긴다.
 * - [screenshotApps] A-04 앱별 칩(파일명에서 얻은 앱 이름). 비어 있으면 전부.
 */
@Serializable
data class MediaFilter(
    val period: DateRange? = null,
    val kinds: Set<KindChip> = emptySet(),
    val sources: Set<MediaSource> = emptySet(),
    val album: AlbumId? = null,
    val sent: SentFilter = SentFilter.ANY,
    val includeArchived: Boolean = false,
    val photosOnly: Boolean = false,
    val screenshotApps: Set<String> = emptySet(),
) {
    /** 화면 키에 넣을 문자열(ADR-0011: 키에는 원시값만). */
    fun encode(): String = ModelJson.encodeToString(serializer(), this)

    companion object {
        val ALL = MediaFilter()
        fun decode(text: String): MediaFilter = ModelJson.decodeFromString(serializer(), text)
    }
}

internal val ModelJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

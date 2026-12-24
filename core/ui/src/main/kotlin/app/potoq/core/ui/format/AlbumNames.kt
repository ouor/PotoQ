package app.potoq.core.ui.format

import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category

/** 이름 없는 앨범(기본·분류)의 화면 이름. 도메인은 문구를 돌려주지 않는다(X-06). */
object AlbumNames {
    fun basic(kind: BasicAlbum): String = when (kind) {
        BasicAlbum.FAVORITES -> "즐겨찾기"
        BasicAlbum.VIDEOS -> "동영상"
        BasicAlbum.RECENT -> "최근 추가"
        BasicAlbum.ARCHIVE -> "보관함"
    }

    fun category(category: Category): String = when (category) {
        Category.RECEIPT_DOCUMENT -> "영수증·서류"
        Category.SLIDE_NOTE -> "슬라이드·필기"
        Category.CHAT_CAPTURE -> "대화 캡처"
        Category.SHOPPING_CAPTURE -> "쇼핑·주문 캡처"
        Category.OTHER_SCREENSHOT -> "그 밖의 스크린샷"
    }

    fun of(album: AlbumSummary): String = album.name
        ?: album.basic?.let(::basic)
        ?: album.category?.let(::category)
        ?: ""

    fun type(type: AlbumType): String = when (type) {
        AlbumType.BASIC -> "기본"
        AlbumType.CATEGORY -> "자동 분류"
        AlbumType.PLACE -> "장소"
        AlbumType.USER -> "내 앨범"
        AlbumType.SMART -> "저장한 검색"
        AlbumType.FOLDER -> "폴더"
    }
}

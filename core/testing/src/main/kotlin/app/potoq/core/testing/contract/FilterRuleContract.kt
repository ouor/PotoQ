package app.potoq.core.testing.contract

import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaSource
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 필터 규칙을 한 번만 적은 작은 라이브러리. 실제(SQL, `:core:database` FilterRuleSqlTest)와 가짜 세계(FakeFilterRuleTest)가
 * 이것을 각자 방식으로 담고 [FilterRuleContract.cases] 를 똑같이 돌린다.
 *
 * 폴더 1 = 보통, 폴더 2 = 분석할 폴더에서 뺌, 폴더 3 = 보관 폴더.
 */
object FilterRuleLibrary {
    data class Photo(
        val id: Long,
        val bucket: Long,
        val kind: MediaKind = MediaKind.IMAGE,
        val source: MediaSource = MediaSource.CAMERA,
        /** 분석 결과 분류. */
        val category: Category? = null,
        /** 사진 하나만 보관. */
        val archived: Boolean = false,
    )

    /**
     * [members] = 내 앨범은 담은 사진, 검색 저장 앨범은 직접 넣은 사진(자동 항목은 [query] 에서 계산).
     */
    data class Album(
        val id: Long,
        val type: AlbumType,
        val members: List<Long> = emptyList(),
        val category: Category? = null,
        val query: SearchQuery? = null,
        val archived: Boolean = false,
    )

    const val EXCLUDED_BUCKET = 2L
    const val ARCHIVED_BUCKET = 3L

    val photos = listOf(
        Photo(1, 1),
        Photo(2, 1, source = MediaSource.SCREENSHOT), // 보관 앨범 13 에 들어 있다
        Photo(3, 1, category = Category.RECEIPT_DOCUMENT),
        Photo(4, EXCLUDED_BUCKET),
        Photo(5, EXCLUDED_BUCKET, category = Category.RECEIPT_DOCUMENT),
        Photo(6, EXCLUDED_BUCKET), // 사용자가 영수증으로 넣음
        Photo(7, ARCHIVED_BUCKET),
        Photo(8, 1, archived = true),
        Photo(9, EXCLUDED_BUCKET, kind = MediaKind.VIDEO), // 검색 저장 앨범 10 에 직접 넣음
    )

    /** 사용자가 분류에 넣은 사진. */
    val categoryIncluded: Map<Long, Category> = mapOf(6L to Category.RECEIPT_DOCUMENT)

    /** 검색 저장 앨범 10 의 질의: 사진 종류만(검색어 없음). 자동 항목 = 이 조건의 검색 결과. */
    val smartQuery = SearchQuery(filter = SearchQuery.DEFAULT_FILTER.copy(kinds = setOf(KindChip.PHOTO)))

    val albums = listOf(
        Album(10, AlbumType.SMART, members = listOf(9), query = smartQuery),
        Album(11, AlbumType.USER, members = listOf(4, 7, 8)),
        Album(12, AlbumType.CATEGORY, category = Category.RECEIPT_DOCUMENT),
        Album(13, AlbumType.USER, members = listOf(2), archived = true),
    )
}

/**
 * 필터 규칙 계약: 보여 주는 곳([MediaSurface])별 보관·분석 제외 폴더 숨김, 앨범 범위(폴더·내 앨범·보관함·분류·검색 저장 앨범),
 * 사진만, 종류 칩, 앨범 안 검색(실제 검색 SearchCore 는 같은 MediaFilterSql.where + AlbumScope 를, 가짜 검색은 같은 matches 를 쓴다). 실제와 가짜가 같은 기대값을 만족해야 한다(규칙을 두 군데 적은 것을 여기서 묶는다).
 */
abstract class FilterRuleContract {

    /** [FilterRuleLibrary] 를 담은 구현에서 [filter] 목록에 나오는 사진 id. */
    abstract fun ids(filter: MediaFilter): Set<Long>

    data class Case(val name: String, val filter: MediaFilter, val expected: Set<Long>)

    @Test
    fun rulesHold() {
        val failures = cases.mapNotNull { c ->
            val got = ids(c.filter)
            if (got == c.expected) null else "${c.name}: expected ${c.expected.sorted()} but was ${got.sorted()}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun everySurfaceIsCovered() {
        assertEquals(MediaSurface.entries.toSet(), cases.map { it.filter.surface }.toSet())
    }

    companion object {
        private fun f(surface: MediaSurface, album: AlbumId? = null) = MediaFilter(surface, album = album)
        private fun stored(id: Long) = AlbumId.Stored(id)
        private fun c(name: String, filter: MediaFilter, vararg expected: Long) = Case(name, filter, expected.toSet())

        // 보관: 7(폴더), 8(사진), 2(보관 앨범). 분석 제외: 4, 5, 6, 9.
        val cases = listOf(
            c("사진 탭: 보관·제외 폴더 숨김", f(MediaSurface.PHOTOS_TAB), 1, 3),
            c("사진 탭 사진만: 스크린샷·영수증(사용자 분류 포함) 숨김", f(MediaSurface.PHOTOS_TAB).copy(photosOnly = true), 1),
            c("사진 탭 규칙은 범위가 있어도 같다", f(MediaSurface.PHOTOS_TAB, AlbumId.Folder(1)), 1, 3),
            c("폴더 앨범(제외 폴더): 다 보인다", f(MediaSurface.ALBUM, AlbumId.Folder(FilterRuleLibrary.EXCLUDED_BUCKET)), 4, 5, 6, 9),
            c("폴더 앨범(보관 폴더): 보인다", f(MediaSurface.ALBUM, AlbumId.Folder(FilterRuleLibrary.ARCHIVED_BUCKET)), 7),
            c("폴더 앨범 사진만", f(MediaSurface.ALBUM, AlbumId.Folder(1)).copy(photosOnly = true), 1, 8),
            c("보관함", f(MediaSurface.ALBUM, AlbumId.Basic(BasicAlbum.ARCHIVE)), 2, 7, 8),
            c("동영상 앨범: 제외 폴더도 보인다", f(MediaSurface.ALBUM, AlbumId.Basic(BasicAlbum.VIDEOS)), 9),
            c("내 앨범: 보관·제외 폴더 사진도 보인다", f(MediaSurface.ALBUM, stored(11)), 4, 7, 8),
            c("보관한 내 앨범 안", f(MediaSurface.ALBUM, stored(13)), 2),
            c("분류 앨범: 분석 결과는 제외 폴더 숨김, 사용자 넣기는 보임", f(MediaSurface.ALBUM, stored(12)), 3, 6),
            c("검색 저장 앨범: 자동 항목은 제외 폴더 숨김, 직접 넣은 것은 보임", f(MediaSurface.ALBUM, stored(10)), 1, 3, 7, 8, 9),
            c("찾기: 보관 보임, 제외 폴더 숨김", f(MediaSurface.SEARCH), 1, 2, 3, 7, 8),
            c("찾기 영수증 칩", f(MediaSurface.SEARCH).copy(kinds = setOf(KindChip.RECEIPT_DOCUMENT)), 3),
            c("찾기 동영상 칩: 제외 폴더 동영상 숨김", f(MediaSurface.SEARCH).copy(kinds = setOf(KindChip.VIDEO))),
            c("라이브러리 전부", f(MediaSurface.LIBRARY), 1, 2, 3, 4, 5, 6, 7, 8, 9),
            // 앨범 안 검색(SEARCH + 앨범): 앨범 범위로 좁히고, 찾기 규칙(제외 폴더 숨김)을 그대로 따른다.
            c("앨범 안 검색: 폴더", f(MediaSurface.SEARCH, AlbumId.Folder(1)), 1, 2, 3, 8),
            c("앨범 안 검색: 제외 폴더는 비어 있다", f(MediaSurface.SEARCH, AlbumId.Folder(FilterRuleLibrary.EXCLUDED_BUCKET))),
            c("앨범 안 검색: 내 앨범", f(MediaSurface.SEARCH, stored(11)), 7, 8),
            c("앨범 안 검색: 분류 앨범", f(MediaSurface.SEARCH, stored(12)), 3),
            c("앨범 안 검색: 검색 저장 앨범", f(MediaSurface.SEARCH, stored(10)), 1, 3, 7, 8),
            c("앨범 안 검색: 보관함", f(MediaSurface.SEARCH, AlbumId.Basic(BasicAlbum.ARCHIVE)), 2, 7, 8),
        )
    }
}

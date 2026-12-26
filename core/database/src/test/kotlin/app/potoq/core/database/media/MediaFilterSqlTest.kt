package app.potoq.core.database.media

import app.potoq.core.model.Category
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.SentFilter
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** [SqlWhere.tables] 가 SQL 이 실제로 읽는 테이블과 같은지 대조한다(무효화 구독이 이 목록을 쓴다). */
class MediaFilterSqlTest {

    private val filters = listOf(
        MediaFilter(),
        MediaFilter(includeArchived = true),
        MediaFilter(photosOnly = true),
        MediaFilter(kinds = setOf(KindChip.RECEIPT_DOCUMENT), includeArchived = true),
        MediaFilter(kinds = setOf(KindChip.SLIDE_NOTE, KindChip.CHAT_CAPTURE, KindChip.SHOPPING_CAPTURE)),
        MediaFilter(kinds = setOf(KindChip.PHOTO, KindChip.VIDEO), includeArchived = true),
        MediaFilter(sent = SentFilter.SENT, includeArchived = true),
        MediaFilter(sent = SentFilter.NOT_SENT),
    )
    private val scopes = listOf(
        null, AlbumScope.Items(1), AlbumScope.Items(1, hideExcludedAuto = true), AlbumScope.OfCategory(Category.SLIDE_NOTE), AlbumScope.Folder(2),
        AlbumScope.Favorites, AlbumScope.Videos, AlbumScope.RecentlyAdded(0), AlbumScope.Archive, AlbumScope.Nothing,
    )

    @Test fun tablesMatchSql() {
        for (f in filters) for (s in scopes) for (analysis in listOf(false, true)) {
            val w = MediaFilterSql.where(f, s, analysisView = analysis)
            assertThat(w.tables).isEqualTo(tablesIn(w.clause) + "media")
        }
    }

    /** 0.9.2: 분석 결과 화면(찾기)만 분석할 폴더 조건을 쓴다. 사진 탭·폴더·내 앨범은 쓰지 않는다. */
    @Test fun analyzedFolderOnlyInAnalysisViews() {
        assertThat(MediaFilterSql.where(MediaFilter(), null, analysisView = true).clause).contains(MediaFilterSql.ANALYZED_FOLDER)
        assertThat(MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.OfCategory(Category.SLIDE_NOTE)).clause)
            .contains(MediaFilterSql.ANALYZED_FOLDER)
        assertThat(MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.Items(1, hideExcludedAuto = true)).clause)
            .contains(MediaFilterSql.ANALYZED_FOLDER)
        for (scope in listOf(null, AlbumScope.Items(1), AlbumScope.Folder(2), AlbumScope.Favorites)) {
            assertThat(MediaFilterSql.where(MediaFilter(includeArchived = true), scope).clause).doesNotContain("analysis_excluded")
        }
    }

    /** 0.9.3: 사진 탭(앨범 범위 없음, 보관 숨김)도 분석할 폴더에서 뺀 폴더를 숨긴다. 폴더 앨범 안에서는 보인다. */
    @Test fun photosTabHidesExcludedFolders() {
        assertThat(MediaFilterSql.where(MediaFilter(), null).clause).contains(MediaFilterSql.ANALYZED_FOLDER)
        assertThat(MediaFilterSql.where(MediaFilter(photosOnly = true), null).clause).contains(MediaFilterSql.ANALYZED_FOLDER)
        assertThat(MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.Folder(2)).clause).doesNotContain("analysis_excluded")
        assertThat(MediaFilterSql.where(MediaFilter(), AlbumScope.Folder(2)).clause).doesNotContain("analysis_excluded")
    }

    @Test fun defaultPhotosTabDoesNotWatchAnalysisTables() {
        val w = MediaFilterSql.where(MediaFilter(), null)
        assertThat(w.tables).doesNotContain("media_features")
        assertThat(w.tables + MediaFilterSql.ROW_TABLES).containsExactly(
            "media", "media_flag", "folder_attr", "album_item", "album", "sent_record",
        )
    }

    @Test fun rowColumnsTablesMatchSql() {
        assertThat(tablesIn(MediaFilterSql.ROW_COLUMNS) + "media").isEqualTo(MediaFilterSql.ROW_TABLES)
    }

    private fun tablesIn(sql: String): Set<String> =
        Regex("""\b(?:FROM|JOIN)\s+([a-z_]+)""").findAll(sql).map { it.groupValues[1] }.toSet()

    /** S2-07: 분류 칩은 같은 이름의 자동 분류 조건을 그대로 쓴다. */
    @Test fun categoryKindChipsUseCategoryCondition() {
        for (chip in KindChip.entries.filter { it.category != null }) {
            val w = MediaFilterSql.where(MediaFilter(kinds = setOf(chip)), null)
            assertThat(w.clause).contains(MediaFilterSql.category(chip.category!!))
        }
    }
}

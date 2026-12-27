package app.potoq.core.database.media

import app.potoq.core.model.Category
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.SentFilter
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** [SqlWhere.tables] 가 SQL 이 실제로 읽는 테이블과 같은지 대조한다(무효화 구독이 이 목록을 쓴다). */
class MediaFilterSqlTest {

    private val conditions = listOf(
        MediaFilter(MediaSurface.PHOTOS_TAB),
        MediaFilter(MediaSurface.PHOTOS_TAB, photosOnly = true),
        MediaFilter(MediaSurface.PHOTOS_TAB, kinds = setOf(KindChip.RECEIPT_DOCUMENT)),
        MediaFilter(MediaSurface.PHOTOS_TAB, kinds = setOf(KindChip.SLIDE_NOTE, KindChip.CHAT_CAPTURE, KindChip.SHOPPING_CAPTURE)),
        MediaFilter(MediaSurface.PHOTOS_TAB, kinds = setOf(KindChip.PHOTO, KindChip.VIDEO)),
        MediaFilter(MediaSurface.PHOTOS_TAB, sent = SentFilter.SENT),
        MediaFilter(MediaSurface.PHOTOS_TAB, sent = SentFilter.NOT_SENT),
    )
    private val scopes = listOf(
        null, AlbumScope.Items(1), AlbumScope.Items(1, hideExcludedAuto = true), AlbumScope.OfCategory(Category.SLIDE_NOTE), AlbumScope.Folder(2),
        AlbumScope.Favorites, AlbumScope.Videos, AlbumScope.RecentlyAdded(0), AlbumScope.Archive, AlbumScope.Nothing,
    )

    @Test fun tablesMatchSql() {
        for (c in conditions) for (surface in MediaSurface.entries) for (s in scopes) {
            val w = MediaFilterSql.where(c.copy(surface = surface), s)
            assertThat(w.tables).isEqualTo(tablesIn(w.clause) + "media")
        }
    }

    /** 보관·분석 제외 폴더 숨김은 보여 주는 곳([MediaSurface])만 정한다. 범위가 없다고 사진 탭 규칙이 되지 않는다. */
    @Test fun surfaceAloneDecidesArchivedAndExcludedFolders() {
        for (surface in MediaSurface.entries) for (scope in listOf(null, AlbumScope.Items(1), AlbumScope.Folder(2), AlbumScope.Favorites)) {
            val clause = MediaFilterSql.where(MediaFilter(surface), scope).clause
            assertThat(clause.contains("NOT ${MediaFilterSql.ARCHIVED}")).isEqualTo(surface.hidesArchived)
            assertThat(clause.contains("analysis_excluded")).isEqualTo(surface.hidesAnalysisExcluded)
        }
    }

    /** 분류·검색 저장 앨범은 앨범 안(보관·제외 폴더 보임)에서도 범위가 분석 결과 쪽 제외 폴더 숨김을 더한다. */
    @Test fun analysisScopesAddExcludedFolderRule() {
        assertThat(MediaFilterSql.where(MediaFilter(MediaSurface.ALBUM), AlbumScope.OfCategory(Category.SLIDE_NOTE)).clause)
            .contains(MediaFilterSql.ANALYZED_FOLDER)
        assertThat(MediaFilterSql.where(MediaFilter(MediaSurface.ALBUM), AlbumScope.Items(1, hideExcludedAuto = true)).clause)
            .contains(MediaFilterSql.ANALYZED_FOLDER)
    }

    /** 앨범을 고른 조건에 범위를 빠뜨리면(앨범 안 검색이 라이브러리 전체를 보던 버그) 바로 실패한다. */
    @Test(expected = IllegalArgumentException::class) fun albumWithoutScopeFails() {
        MediaFilterSql.where(MediaFilter(MediaSurface.SEARCH, album = app.potoq.core.model.AlbumId.Folder(1)), null)
    }

    @Test fun defaultPhotosTabDoesNotWatchAnalysisTables() {
        val w = MediaFilterSql.where(MediaFilter(MediaSurface.PHOTOS_TAB), null)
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
            val w = MediaFilterSql.where(MediaFilter(MediaSurface.PHOTOS_TAB, kinds = setOf(chip)), null)
            assertThat(w.clause).contains(MediaFilterSql.category(chip.category!!))
        }
    }
}

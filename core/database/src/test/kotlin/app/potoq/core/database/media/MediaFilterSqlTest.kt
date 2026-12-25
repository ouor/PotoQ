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
        null, AlbumScope.Items(1), AlbumScope.OfCategory(Category.SLIDE_NOTE), AlbumScope.Folder(2),
        AlbumScope.Favorites, AlbumScope.Videos, AlbumScope.RecentlyAdded(0), AlbumScope.Archive, AlbumScope.Nothing,
    )

    @Test fun tablesMatchSql() {
        for (f in filters) for (s in scopes) {
            val w = MediaFilterSql.where(f, s)
            assertThat(w.tables).isEqualTo(tablesIn(w.clause) + "media")
        }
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

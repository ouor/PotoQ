package app.potoq.core.media.sync

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScanKeysetTest {

    @Test fun firstPageReadsNonNullDatesNewestFirst() {
        val q = ScanKeyset.query(null, "datetaken", "_id")
        assertThat(q.selection).isEqualTo("datetaken IS NOT NULL")
        assertThat(q.args).isEmpty()
        assertThat(q.sortOrder).isEqualTo("datetaken DESC, _id DESC")
    }

    @Test fun nextPageContinuesAfterLastRow() {
        val q = ScanKeyset.query(ScanKeyset.Key(false, 500L, 42L), "datetaken", "_id")
        assertThat(q.selection).isEqualTo("datetaken IS NOT NULL AND (datetaken < ? OR (datetaken = ? AND _id < ?))")
        assertThat(q.args).containsExactly("500", "500", "42").inOrder()
    }

    @Test fun nullDatesComeLastById() {
        assertThat(ScanKeyset.query(ScanKeyset.Key.NULL_PHASE_START, "datetaken", "_id").selection).isEqualTo("datetaken IS NULL")
        val q = ScanKeyset.query(ScanKeyset.Key(true, null, 7L), "datetaken", "_id")
        assertThat(q.selection).isEqualTo("datetaken IS NULL AND _id < ?")
        assertThat(q.args).containsExactly("7")
        assertThat(q.sortOrder).isEqualTo("_id DESC")
    }

    @Test fun shortPageMovesToNullPhaseThenEnds() {
        assertThat(ScanKeyset.next(null, rawCount = 3, limit = 10, lastDateTaken = 1, lastId = 1))
            .isEqualTo(ScanKeyset.Key.NULL_PHASE_START)
        assertThat(ScanKeyset.next(ScanKeyset.Key.NULL_PHASE_START, rawCount = 0, limit = 10, lastDateTaken = null, lastId = null))
            .isNull()
        assertThat(ScanKeyset.next(ScanKeyset.Key.NULL_PHASE_START, rawCount = 10, limit = 10, lastDateTaken = null, lastId = 3))
            .isEqualTo(ScanKeyset.Key(true, null, 3))
    }

    /** OFFSET 이면 한 행을 건너뛰는 상황: 첫 페이지를 읽은 뒤 앞쪽 행이 지워진다. 키셋은 남은 행을 모두 읽는다. */
    @Test fun deletionAheadOfCursorDoesNotSkipRows() {
        val store = FakeStore((1L..25L).map { Row(it, dateTaken = if (it <= 20) it * 1000 else null) })
        val seen = mutableListOf<Long>()
        var key: ScanKeyset.Key? = null
        var pages = 0
        do {
            val (rows, next) = store.page(key, limit = 5)
            seen += rows.map { it.id }
            if (pages++ == 0) store.rows.removeIf { it.id == 20L } // 이미 읽은 맨 앞 행 삭제
            key = next
        } while (key != null)
        assertThat(seen.toSet()).containsAtLeastElementsIn(store.rows.map { it.id })
        assertThat(seen.take(5)).containsExactly(20L, 19L, 18L, 17L, 16L).inOrder()
        // 날짜 없는 행은 맨 뒤
        assertThat(seen.takeLast(5)).containsExactly(25L, 24L, 23L, 22L, 21L).inOrder()
    }

    @Test fun offsetPagingWouldHaveSkipped() {
        // 대조: 같은 상황에서 OFFSET 페이지는 한 행(15)을 놓친다. 이 시험이 실패하면 위 시험의 전제가 틀린 것.
        val rows = (1L..20L).map { Row(it, it * 1000) }.sortedByDescending { it.dateTaken }.toMutableList()
        val seen = mutableListOf<Long>()
        var offset = 0
        while (offset < rows.size) {
            seen += rows.drop(offset).take(5).map { it.id }
            if (offset == 0) rows.removeIf { it.id == 20L }
            offset += 5
        }
        assertThat(seen).doesNotContain(15L)
    }

    private data class Row(val id: Long, val dateTaken: Long?)

    /** MediaStore 를 흉내 낸다: [ScanKeyset.query] 의 SQL 과 같은 조건·순서를 Kotlin 으로 계산. */
    private class FakeStore(initial: List<Row>) {
        val rows = initial.toMutableList()

        fun page(after: ScanKeyset.Key?, limit: Int): Pair<List<Row>, ScanKeyset.Key?> {
            val nullPhase = after?.nullPhase == true
            val matched = if (!nullPhase) {
                rows.filter { r ->
                    val t = r.dateTaken ?: return@filter false
                    after?.dateTaken == null || after.id == null || t < after.dateTaken || (t == after.dateTaken && r.id < after.id)
                }.sortedWith(compareByDescending<Row> { it.dateTaken }.thenByDescending { it.id })
            } else {
                rows.filter { it.dateTaken == null && (after!!.id == null || it.id < after.id!!) }.sortedByDescending { it.id }
            }
            val page = matched.take(limit)
            val last = page.lastOrNull()
            return page to ScanKeyset.next(after, page.size, limit, last?.dateTaken, last?.id)
        }
    }
}

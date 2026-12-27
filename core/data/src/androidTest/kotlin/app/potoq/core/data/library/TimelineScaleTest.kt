package app.potoq.core.data.library

import android.util.Log
import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.TimelineRow
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureNanoTime

/**
 * M1 첫 주 4만 장 시험(ARCHITECTURE 2.9 r2 7). 합성 DB 행으로 레이아웃·첫 페이지·3년 전 점프·indexOf 를 잰다.
 * 결과는 logcat `PotoqScale` (docs/dev/core-b/MEASUREMENTS.md 에 옮겨 적는다).
 */
@RunWith(AndroidJUnit4::class)
class TimelineScaleTest {
    private lateinit var db: PotoqDatabase
    private val now = 1_798_000_000_000L // 2026-12 근처 고정

    @Before
    fun setUp(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.deleteDatabase("scale-test.db")
        db = PotoqDatabases.build(ctx, Dispatchers.IO, "scale-test.db")
        val ms = measureNanoTime { SyntheticLibrary.populate(db, 40_000, now) } / 1e6
        log("populate 40000 rows: %.0f ms".format(ms))
    }

    @After
    fun tearDown() {
        db.close()
        InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase("scale-test.db")
    }

    private fun log(msg: String) = Log.i("PotoqScale", msg)

    private inline fun <T> timed(label: String, repeat: Int = 5, block: () -> T): T {
        var result: T = block() // 예열
        val times = (1..repeat).map { measureNanoTime { result = block() } / 1e6 }
        log("$label: median %.1f ms (min %.1f, max %.1f)".format(times.sorted()[times.size / 2], times.min(), times.max()))
        return result
    }

    @Test
    fun layoutPagesAndJumps(): Unit = runBlocking {
        val q = TimelineQueries(db.mediaDao())
        val filter = MediaFilter(MediaSurface.PHOTOS_TAB)
        val layout = timed("layout ALL") { runBlocking { q.layout(filter, null) } }
        log("layout: media=${layout.mediaCount} days=${layout.dayCount} total=${layout.totalItems}")
        assertThat(layout.mediaCount).isEqualTo(40_000)

        timed("layout photosOnly") { runBlocking { q.layout(MediaFilter(MediaSurface.PHOTOS_TAB, photosOnly = true), null) } }
        timed("layout folder") { runBlocking { q.layout(filter, AlbumScope.Folder(1)) } }

        val source = { TimelinePagingSource(q, filter) { null } }
        val first = timed("first page (refresh 300 @0)") {
            runBlocking { source().load(PagingSource.LoadParams.Refresh(0, 300, true)) }
        } as PagingSource.LoadResult.Page
        assertThat(first.data.first()).isInstanceOf(TimelineRow.DayHeader::class.java)
        assertThat(first.data.size).isEqualTo(300)

        // 3년 전으로 점프: 그 달 첫 머리글 인덱스에서 refresh
        val target = layout.months.first { it.monthKey <= (layout.days[0] / 100) - 300 }
        val jump = timed("jump 3y (refresh 300 @${target.firstIndex})") {
            runBlocking { source().load(PagingSource.LoadParams.Refresh(target.firstIndex, 300, true)) }
        } as PagingSource.LoadResult.Page
        assertThat(jump.itemsBefore + jump.data.size + jump.itemsAfter).isEqualTo(layout.totalItems)

        timed("append 300 @20000") { runBlocking { source().load(PagingSource.LoadParams.Append(20_000, 300, true)) } }

        val sample = (jump.data.filterIsInstance<TimelineRow.Cell>()[10]).item.ref
        val index = timed("indexOf") { runBlocking { q.indexOf(layout, filter, null, sample) } }
        val at = (source().load(PagingSource.LoadParams.Refresh(index!!, 1, false)) as PagingSource.LoadResult.Page)
        assertThat(at.data.filterIsInstance<TimelineRow.Cell>().map { it.item.ref }).contains(sample)

        timed("refsInDay") { runBlocking { q.refsInDay(filter, null, layout.days[3]) } }
    }
}

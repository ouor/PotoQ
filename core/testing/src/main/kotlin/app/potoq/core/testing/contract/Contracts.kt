package app.potoq.core.testing.contract

import androidx.paging.testing.asSnapshot
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PeriodPreset
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.TimelineRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * 계약 테스트 기반 클래스(ARCHITECTURE 5.1). Fake 와 실제 구현이 같은 테스트를 통과해야 한다.
 * 실제 구현 테스트는 이 클래스를 상속하고 subject·fixture 를 채운다(기기 테스트 또는 Robolectric).
 *
 *   class MediaStoreLibraryRepositoryTest : LibraryRepositoryContract() {
 *       override fun subject() = ...
 *       override suspend fun knownRefs(count: Int) = ...
 *   }
 */

/** 확인이 필요한 동작을 승인까지 마친다(계약 테스트 공용). */
suspend fun ActionResult.confirmedBy(actions: MediaActions): ActionResult =
    if (this is ActionResult.NeedsUserConfirmation) actions.complete(token, granted = true) else this

abstract class LibraryRepositoryContract {
    abstract fun subject(): LibraryRepository

    /** 라이브러리에 확실히 있는 사진(최신순 앞쪽) [count] 장. 최소 30장 이상이 있는 데이터로 준비한다. */
    abstract suspend fun knownRefs(count: Int): List<MediaRef>

    @Test
    fun layoutCountsAreConsistent() = runTest {
        val layout = subject().layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first()
        assertFalse("contract needs a non-empty library", layout.isEmpty)
        assertEquals(layout.mediaCount + layout.dayCount, layout.totalItems)
        for (d in 1 until layout.dayCount) {
            assertTrue("days descending", layout.days[d] < layout.days[d - 1])
            assertEquals(layout.firstIndex[d - 1] + layout.counts[d - 1] + 1, layout.firstIndex[d])
        }
    }

    @Test
    fun timelineRowsFollowLayout() = runTest {
        val repo = subject()
        val layout = repo.layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first()
        val rows = repo.timeline(MediaFilter(MediaSurface.PHOTOS_TAB)).asSnapshot()
        val first = rows.first()
        assertTrue(first is TimelineRow.DayHeader)
        assertEquals(layout.days[0], (first as TimelineRow.DayHeader).dayKey)
        assertEquals(layout.counts[0], first.count)
        if (layout.dayCount > 1 && layout.firstIndex[1] < rows.size) {
            val second = rows[layout.firstIndex[1]]
            assertTrue("header at firstIndex[1]", second is TimelineRow.DayHeader)
        }
        rows.filterIsInstance<TimelineRow.Cell>().take(50).forEach { cell ->
            assertEquals(cell.item.dayKey, (rows.take(rows.indexOf(cell)).last { it is TimelineRow.DayHeader } as TimelineRow.DayHeader).dayKey)
        }
    }

    @Test
    fun indexOfPointsAtTheItem() = runTest {
        val repo = subject()
        val ref = knownRefs(3).last()
        val index = repo.indexOf(MediaFilter(MediaSurface.PHOTOS_TAB), ref)
        assertNotNull(index)
        val rows = repo.timeline(MediaFilter(MediaSurface.PHOTOS_TAB)).asSnapshot()
        assertEquals(ref, (rows[index!!] as TimelineRow.Cell).item.ref)
    }

    @Test
    fun itemAndDetailsResolve() = runTest {
        val ref = knownRefs(1).single()
        val item = subject().item(ref).first()
        assertEquals(ref, item?.ref)
        assertEquals(ref, subject().details(ref)?.item?.ref)
    }

    @Test
    fun refsInDayMatchesHeaderCount() = runTest {
        val repo = subject()
        val layout = repo.layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first()
        assertEquals(layout.counts[0], repo.refsInDay(MediaFilter(MediaSurface.PHOTOS_TAB), layout.days[0]).size)
    }
}

abstract class MediaActionsContract {
    abstract fun actions(): MediaActions
    abstract fun library(): LibraryRepository
    abstract suspend fun knownRefs(count: Int): List<MediaRef>

    /** 시스템 확인이 필요한 요청의 종류(실제 구현 시험이 사용자 승인 뒤 MediaStore 상태를 흉내 낼 때 쓴다). */
    enum class Op { TRASH, RESTORE, FAVORITE, UNFAVORITE }

    /**
     * 확인이 필요한 결과를 승인까지 마친다. 기본은 바로 `complete(granted = true)`(가짜 구현).
     * 실제 구현 시험은 시스템 대화상자 대신 MediaStore 를 같은 상태로 바꾼 뒤 complete 를 부르도록 덮어쓴다.
     */
    protected open suspend fun approve(result: ActionResult, op: Op, refs: List<MediaRef>): ActionResult =
        result.confirmedBy(actions())

    private suspend fun favorite(refs: List<MediaRef>, on: Boolean) =
        approve(actions().setFavorite(refs, on), if (on) Op.FAVORITE else Op.UNFAVORITE, refs)

    @Test
    fun trashHidesAndRestoreBrings() = runTest {
        val refs = knownRefs(1)
        val ref = refs.single()
        assertEquals(ActionResult.Done, approve(actions().trash(refs), Op.TRASH, refs))
        assertNull(library().item(ref).first())
        assertEquals(ActionResult.Done, approve(actions().restore(refs), Op.RESTORE, refs))
        assertNotNull(library().item(ref).first())
    }

    @Test
    fun favoriteToggles() = runTest {
        val ref = knownRefs(2).last()
        val before = library().item(ref).first()!!.isFavorite
        favorite(listOf(ref), !before)
        assertEquals(!before, library().item(ref).first()!!.isFavorite)
        favorite(listOf(ref), before)
    }

    @Test
    fun tokenIsSingleUse() = runTest {
        val result = actions().trash(knownRefs(1))
        if (result is ActionResult.NeedsUserConfirmation) {
            actions().complete(result.token, granted = false)
            assertEquals(ActionResult.Failed(FailReason.INVALID_INPUT), actions().complete(result.token, granted = true))
        }
    }

    @Test
    fun warningsCountFavorites() = runTest {
        val ref = knownRefs(4).last()
        favorite(listOf(ref), true)
        val warnings = actions().deletionWarnings(listOf(ref))
        assertEquals(1, warnings.favoriteCount)
        assertTrue(ref in warnings.flagged)
    }
}

abstract class BasketRepositoryContract {
    abstract fun subject(): BasketRepository
    abstract suspend fun knownRefs(count: Int): List<MediaRef>

    @Test
    fun addKeepsOrderAndIgnoresDuplicates() = runTest {
        val basket = subject()
        basket.clear()
        val (a, b, c) = knownRefs(3)
        basket.add(listOf(a, b))
        basket.add(listOf(b, c))
        assertEquals(listOf(a, b, c), basket.basket().first().map { it.ref })
    }

    @Test
    fun moveAndRemove() = runTest {
        val basket = subject()
        basket.clear()
        val (a, b, c) = knownRefs(3)
        basket.add(listOf(a, b, c))
        basket.move(0, 2)
        assertEquals(listOf(b, c, a), basket.basket().first().map { it.ref })
        basket.remove(listOf(c))
        assertEquals(listOf(b, a), basket.basket().first().map { it.ref })
        basket.clear()
        assertTrue(basket.basket().first().isEmpty())
    }
}

abstract class AlbumRepositoryContract {
    abstract fun subject(): AlbumRepository
    abstract suspend fun knownRefs(count: Int): List<MediaRef>

    @Test
    fun createAddRemoveDelete() = runTest {
        val albums = subject()
        val refs = knownRefs(3)
        val id = albums.create("계약 테스트")
        albums.add(id, refs)
        albums.add(id, refs.take(1)) // 중복 무시
        assertEquals(3, albums.album(AlbumId.Stored(id)).first()?.count)
        albums.remove(id, refs.take(1))
        assertEquals(2, albums.refs(AlbumId.Stored(id), MediaFilter(MediaSurface.ALBUM)).size)
        albums.rename(id, "새 이름")
        assertEquals("새 이름", albums.album(AlbumId.Stored(id)).first()?.name)
        albums.delete(id)
        assertNull(albums.album(AlbumId.Stored(id)).first())
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankNameRejected() = runTest {
        subject().create("  ")
    }
}

abstract class SearchRepositoryContract {
    abstract fun subject(): SearchRepository

    @Test
    fun parseExtractsPeriod() {
        val parsed = subject().parse("지난달 영수증")
        assertEquals(PeriodPreset.LAST_MONTH, parsed.period?.preset)
        assertEquals("영수증", parsed.remainingText)
        assertEquals(0, parsed.period?.sourceStart)
        assertEquals(3, parsed.period?.sourceEndExclusive)
    }

    @Test
    fun parseWithoutPeriod() {
        val parsed = subject().parse("  눈사람 ")
        assertNull(parsed.period)
        assertEquals("눈사람", parsed.remainingText)
    }

    @Test
    fun emptyQueryGivesEmptyResult() = runTest {
        assertTrue(subject().search(SearchQuery()).first().isEmpty)
    }

    @Test
    fun historyKeepsTenMostRecent() = runTest {
        val repo = subject()
        repo.deleteHistory(null)
        repeat(12) { repo.recordHistory(SearchQuery("q$it")) }
        val history = repo.history().first()
        assertEquals(10, history.size)
        assertEquals("q11", history.first().query.text)
    }
}

abstract class SettingsRepositoryContract {
    abstract fun subject(): SettingsRepository

    @Test
    fun updateIsVisible() = runTest {
        val repo = subject()
        repo.update { it.copy(largeScreen = true, gridColumns = 3) }
        val s = repo.settings().first()
        assertTrue(s.largeScreen)
        assertEquals(3, s.gridColumns)
    }
}

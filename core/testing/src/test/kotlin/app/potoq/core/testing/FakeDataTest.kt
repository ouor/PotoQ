package app.potoq.core.testing

import app.potoq.core.model.ActionResult
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.ModelState
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.testing.fake.AccessScenario
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import app.potoq.core.testing.fake.ModelScenario
import androidx.paging.testing.asSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UI 가 모든 상태를 그릴 수 있을 만큼 Fake 데이터가 다양한지 확인한다. */
class FakeDataTest {

    @Test
    fun mediumLibraryHasEveryKindOfData() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val layout = f.library.layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first()
        assertTrue(layout.mediaCount > 1500)
        assertTrue("several months", layout.months.size >= 6)

        val cleanup = f.cleanup.summary().first()
        CleanupKind.entries.filter { it.isCard }.forEach { kind ->
            assertTrue("cleanup card $kind has items", cleanup.cards.first { it.kind == kind }.count > 0)
        }
        val overview = f.albums.albums().first()
        assertEquals(5, overview.categories.size)
        assertTrue(overview.userAlbums.isNotEmpty())
        assertTrue(overview.folders.size >= 4)
    }

    @Test
    fun searchEmitsPartialThenComplete() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val phases = f.search.search(SearchQuery("영수증")).take(2).toList()
        assertEquals(listOf(SearchPhase.PARTIAL, SearchPhase.COMPLETE), phases.map { it.phase })
        assertTrue(phases.last().count > 0)
        assertTrue("ocr snippet present", phases.last().groups.flatMap { it.hits }.any { it.snippet != null })
    }

    @Test
    fun withoutModelSearchHasNoSemantic() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.SMALL, model = ModelScenario.NOT_INSTALLED))
        val result = f.search.search(SearchQuery("눈사람")).first()
        assertFalse(result.semanticAvailable)
        assertEquals(ModelState.NotInstalled, f.model.state().first())
    }

    @Test
    fun accessNoneEmptiesLibrary() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.SMALL, access = AccessScenario.NONE))
        assertTrue(f.library.layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first().isEmpty)
        f.scenarios.update { it.copy(access = AccessScenario.PARTIAL) }
        assertEquals(24, f.library.layout(MediaFilter(MediaSurface.PHOTOS_TAB)).first().mediaCount)
    }

    @Test
    fun similarFindsBurstNeighbours() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val burst = f.world.current.visible.first { it.burst != null }
        val result = f.similar.similarTo(listOf(burst.item.ref))
        assertTrue(result.available)
        assertTrue(result.sameDay.isNotEmpty())
    }

    @Test
    fun trashListsFewestDaysLeftFirst() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val items = f.trash.trash().asSnapshot()
        assertTrue(items.size > 1)
        assertEquals(items.sortedBy { it.expiresAt }.map { it.expiresAt }, items.map { it.expiresAt })
        assertTrue(items.first().daysLeft < items.last().daysLeft)
    }

    @Test
    fun reviewPrechecksSharpestAndAlbumPhotosAndAppliesOnce() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val review = f.cleanup.review(CleanupKind.SIMILAR_BURST).first()
        assertTrue(review.bundles.isNotEmpty())
        review.bundles.forEach { g ->
            assertTrue(g.members.none { it.item.isFavorite })
            assertTrue(g.recommended!! in g.reviewKeep)
            g.members.filter { it.inUserAlbum }.forEach { assertTrue(it.item.ref in g.reviewKeep) }
        }
        val discard = review.defaultDiscard.map { it.item.ref }
        assertTrue(discard.isNotEmpty())

        // 그 사이 즐겨찾기가 된 사진은 조용히 빠진다.
        val favored = discard.first()
        f.actions.setFavorite(listOf(favored), true)
        val applied = f.cleanup.trashReview(CleanupKind.SIMILAR_BURST, discard)
        assertEquals(ActionResult.Done, applied.result)
        assertEquals(discard.drop(1), applied.trashed)
        val trashed = f.world.current.trashed.keys
        assertFalse(favored.id in trashed)
        assertTrue(discard.drop(1).all { it.id in trashed })
        val after = f.cleanup.review(CleanupKind.SIMILAR_BURST).first().bundles.flatMap { g -> g.members.map { it.item.ref } }.toSet()
        assertTrue(discard.none { it in after })
    }

    @Test
    fun cardCountEqualsReviewDefaultEqualsTrashedAndTotalCountsEachPhotoOnce() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val summary = f.cleanup.summary().first()
        val union = LinkedHashSet<app.potoq.core.model.MediaRef>()
        for (kind in listOf(CleanupKind.SIMILAR_BURST, CleanupKind.DUPLICATE)) {
            val review = f.cleanup.review(kind).first()
            val card = summary.cards.single { it.kind == kind }
            assertEquals(review.defaultDiscard.size, card.count)
            assertEquals(review.defaultDiscardBytes, card.bytes)
            union += review.defaultDiscard.map { it.item.ref }
        }
        for (kind in listOf(CleanupKind.BLURRY, CleanupKind.OLD_CAPTURE)) union += f.cleanup.candidateRefs(kind)
        assertEquals(f.library.totalBytes(union), summary.reclaimableBytes)

        val burst = f.cleanup.review(CleanupKind.SIMILAR_BURST).first()
        val applied = f.cleanup.trashReview(CleanupKind.SIMILAR_BURST, burst.defaultDiscard.map { it.item.ref })
        assertEquals(summary.cards.single { it.kind == CleanupKind.SIMILAR_BURST }.count, applied.trashed.size)
    }
}

package app.potoq.core.domain.usecase

import app.potoq.core.domain.MediaActions
import app.potoq.core.model.ActionResult
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.RawPair
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2B-18: 짝이 남으면 고르기 단계로, withPairs 면 짝까지 한 번에 휴지통으로. */
class TrashWithWarningsUseCaseTest {
    private fun ref(id: Long) = MediaRef(id, MediaKind.IMAGE)

    private class Recorder(val warnings: DeletionWarnings) {
        val trashed = ArrayList<List<MediaRef>>()
        val actions = java.lang.reflect.Proxy.newProxyInstance(
            MediaActions::class.java.classLoader, arrayOf(MediaActions::class.java),
        ) { _, m, args ->
            when (m.name) {
                "deletionWarnings" -> warnings
                "trash" -> {
                    @Suppress("UNCHECKED_CAST")
                    trashed += (args!![0] as Collection<MediaRef>).toList()
                    ActionResult.Done
                }
                else -> throw UnsupportedOperationException(m.name)
            }
        } as MediaActions
    }

    private val pairs = listOf(RawPair(ref(1), ref(11), pairIsRaw = true), RawPair(ref(2), ref(12), pairIsRaw = false), RawPair(ref(3), ref(11), true))

    @Test fun rawPairsAloneAskForAChoice() = runTest {
        val w = DeletionWarnings.none(3).copy(rawPairs = pairs)
        val plan = TrashWithWarningsUseCase(Recorder(w).actions).check(listOf(ref(1), ref(2), ref(3)))
        assertTrue(plan is TrashPlan.NeedsChoice)
        val none = TrashWithWarningsUseCase(Recorder(DeletionWarnings.none(1)).actions).check(listOf(ref(1)))
        assertTrue(none is TrashPlan.Ready)
    }

    @Test fun withPairsAddsDistinctPairsAndDefaultLeavesThemOut() = runTest {
        val w = DeletionWarnings.none(3).copy(rawPairs = pairs)
        val refs = listOf(ref(1), ref(2), ref(3))
        val r = Recorder(w)
        val use = TrashWithWarningsUseCase(r.actions)
        use.execute(refs, TrashChoice.ALL, w)
        use.execute(refs, TrashChoice.ALL, w, withPairs = true)
        assertEquals(listOf(refs, refs + listOf(ref(11), ref(12))), r.trashed)
    }

    @Test fun skipFlaggedStillAddsPairs() = runTest {
        val w = DeletionWarnings(3, 1, 0, 0, emptyList(), setOf(ref(2)), rawPairs = pairs.take(1))
        val r = Recorder(w)
        TrashWithWarningsUseCase(r.actions).execute(listOf(ref(1), ref(2), ref(3)), TrashChoice.SKIP_FLAGGED, withPairs = true)
        assertEquals(listOf(listOf(ref(1), ref(3), ref(11))), r.trashed)
    }
}

package app.potoq.feature.cleanup

import app.potoq.core.common.diag.UsageEvent
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.CleanupKind
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import app.potoq.core.ui.selection.SelectionActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 2B-19: [다음 묶음] = skipGroup. 지우지 않고 다음 묶음으로, 마지막이면 끝. */
@OptIn(ExperimentalCoroutinesApi::class)
class PickSkipGroupTest {
    private val events = mutableListOf<UsageEvent>()
    private val usage = object : UsageLog {
        override fun record(event: UsageEvent) {
            events += event
        }
    }
    private val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
    private val kind = CleanupKind.SIMILAR_BURST

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(): PickViewModel {
        val trash = TrashWithWarningsUseCase(f.actions)
        val sel = SelectionActions(f.basket, f.actions, f.albums, trash, ShareUseCase(f.basket, f.settings), usage)
        return PickViewModel(f.cleanup, trash, sel, usage, ReviewMarks())
    }

    @Test
    fun skipGoesToNextBundleWithoutDeleting() = runBlocking {
        val ids = f.cleanup.groupIds(kind).first()
        assertTrue("fake needs 2+ bundles, got ${ids.size}", ids.size >= 2)
        val members = f.cleanup.group(ids[0]).first()!!.members.size
        val vm = vm()
        vm.start(kind.name, ids[0])
        assertEquals(0, vm.index.value)

        vm.skipGroup()

        assertEquals(1, vm.index.value)
        assertEquals(ids, f.cleanup.groupIds(kind).first())
        assertEquals(members, f.cleanup.group(ids[0]).first()!!.members.size)
        assertTrue(events.contains(UsageEvent.Action("pick_skip_group", 1, null)))
        assertFalse(vm.done)
    }

    @Test
    fun skipOnLastBundleFinishes() = runBlocking {
        val ids = f.cleanup.groupIds(kind).first()
        val vm = vm()
        vm.start(kind.name, ids.last())
        assertEquals(ids.lastIndex, vm.index.value)

        vm.skipGroup()
        assertTrue(vm.done)
        vm.skipGroup()
        assertEquals(ids.size, vm.index.value)
    }
}

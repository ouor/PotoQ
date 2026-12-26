package app.potoq.feature.settings

import app.potoq.core.common.diag.UsageLog
import app.potoq.core.testing.fake.FakeDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 설정 › 분석할 폴더: 기본은 모두 체크, 체크를 바꾸면 바로 저장되고 목록·설정 홈 값에 반영된다. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisFoldersViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun allFoldersIncludedByDefaultAndToggleAppliesImmediately() = runTest(UnconfinedTestDispatcher()) {
        val f = FakeDomain()
        val vm = AnalysisFoldersViewModel(f.library, f.analysis, UsageLog.None)
        val collect = launch { vm.folders.collect {} }

        val first = vm.folders.filterNotNull().first()
        assertTrue(first.size >= 2)
        assertTrue(first.all { it.included })
        val target = first[1]
        assertEquals(f.library.folders().first().single { it.bucketId == target.bucketId }.count, target.count)

        vm.setIncluded(target.bucketId, false).join()
        val off = vm.folders.filterNotNull().first { rows -> rows.any { !it.included } }
        assertFalse(off.single { it.bucketId == target.bucketId }.included)
        assertTrue(off.filter { it.bucketId != target.bucketId }.all { it.included })
        // 사진은 그대로 보인다(폴더 목록에서 빠지지 않음).
        assertEquals(first.map { it.bucketId }, off.map { it.bucketId })
        assertTrue(f.library.folders().first().single { it.bucketId == target.bucketId }.isAnalysisExcluded)

        vm.setIncluded(target.bucketId, true).join()
        assertTrue(vm.folders.filterNotNull().first { rows -> rows.all { it.included } }.isNotEmpty())
        collect.cancel()
    }

    @Test
    fun selectAllAndNone() = runTest(UnconfinedTestDispatcher()) {
        val f = FakeDomain()
        val vm = AnalysisFoldersViewModel(f.library, f.analysis, UsageLog.None)
        val collect = launch { vm.folders.collect {} }
        val first = vm.folders.filterNotNull().first()
        assertEquals(androidx.compose.ui.state.ToggleableState.On, allState(first))

        vm.setAllIncluded(false).join()
        val none = vm.folders.filterNotNull().first { rows -> rows.none { it.included } }
        assertEquals(androidx.compose.ui.state.ToggleableState.Off, allState(none))

        vm.setIncluded(first[0].bucketId, true).join()
        val one = vm.folders.filterNotNull().first { rows -> rows.count { it.included } == 1 }
        assertEquals(androidx.compose.ui.state.ToggleableState.Indeterminate, allState(one))

        vm.setAllIncluded(true).join()
        assertEquals(androidx.compose.ui.state.ToggleableState.On, allState(vm.folders.filterNotNull().first { rows -> rows.all { it.included } }))
        collect.cancel()
    }
}

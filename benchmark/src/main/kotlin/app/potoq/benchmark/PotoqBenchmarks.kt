package app.potoq.benchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.benchmark.BenchUi.PACKAGE
import app.potoq.benchmark.BenchUi.args
import app.potoq.benchmark.BenchUi.flingGrid
import app.potoq.benchmark.BenchUi.grantPermissions
import app.potoq.benchmark.BenchUi.openViewerAndBack
import app.potoq.benchmark.BenchUi.waitForGrid
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N-02 등 성능 목표 측정(코어 C, M4). 대상: :app benchmark 변형(`com.ouor.potoq.bench`, 디버그 아님, 릴리스 코드).
 * - 준비: 시험 폴더에 가짜 사진 `potoq.photos` 장(기본 40,000), 권한은 각 반복 준비 단계에서 `pm grant`.
 * - 끝: 가짜 사진 삭제(`potoq.keepPhotos=true` 면 남긴다, 같은 날 반복 측정용).
 * - 컴파일: `potoq.compilation=none|partial`([BenchUi.compilation]).
 * - 기기에는 사용자 사진도 있을 수 있다: 이 테스트는 화면을 찍지 않고 프레임·시간 숫자만 남긴다(TEAM_RULES 개인정보).
 *
 * 실행: `ANDROID_SERIAL=<기기> ./gradlew :benchmark:connectedBenchmarkAndroidTest
 *        -Pandroid.testInstrumentationRunnerArguments.class=app.potoq.benchmark.PotoqBenchmarks`
 * 결과: benchmark/build/outputs/connected_android_test_additional_output/ (JSON + perfetto 추적)
 */
@RunWith(AndroidJUnit4::class)
class PotoqBenchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test
    fun coldStart() = rule.measureRepeated(
        packageName = PACKAGE,
        compilationMode = BenchUi.compilation,
        metrics = listOf(StartupTimingMetric()),
        iterations = 10,
        startupMode = StartupMode.COLD,
        setupBlock = { grantPermissions() },
    ) {
        startActivityAndWait()
        waitForGrid()
    }

    @Test
    fun gridFling() = rule.measureRepeated(
        packageName = PACKAGE,
        compilationMode = BenchUi.compilation,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            grantPermissions()
            startActivityAndWait()
            waitForSyncOnce()
        },
    ) {
        flingGrid(down = 4, up = 2)
    }

    /**
     * 목표 200 ms: 앱의 비동기 구간 `viewer.open`(그리드 칸 누름 → 현재 페이지 원본 화질 첫 프레임, UI-1 1c0fbb5).
     * 그리드 칸을 눌러야 구간이 시작된다(검색·담기에서 연 뷰어는 아님).
     * 안쪽 구간(UI-1 c1379aa): nav = 탭→뷰어 첫 컴포지션, data = →페이저 목록·시작 위치, image = 현재 사진→원본 화질.
     */
    @OptIn(ExperimentalMetricApi::class)
    @Test
    fun viewerOpen() = rule.measureRepeated(
        packageName = PACKAGE,
        compilationMode = BenchUi.compilation,
        metrics = listOf("viewer.open", "viewer.open.nav", "viewer.open.data", "viewer.open.image")
            .map { TraceSectionMetric(it, TraceSectionMetric.Mode.First) } + FrameTimingMetric(),
        iterations = 10,
        startupMode = StartupMode.WARM,
        setupBlock = {
            grantPermissions()
            startActivityAndWait()
            waitForSyncOnce()
        },
    ) {
        openViewerAndBack(VIEWER_SETTLE_MS) // 원본 디코딩·전환이 끝날 때까지의 프레임을 함께 잰다
    }

    /**
     * 처음 한 번은 앱이 MediaStore 를 미러로 읽는 동안(4만 장, 수십 초) 기다린다. 그 뒤 반복은 이미 동기화된 상태에서 잰다.
     * 대기 시간은 인자 `potoq.syncWaitSec`(기본 90).
     */
    private fun MacrobenchmarkScope.waitForSyncOnce() {
        waitForGrid()
        if (synced) return
        Thread.sleep(syncWaitSec * 1000L)
        synced = true
    }

    companion object {
        private const val VIEWER_SETTLE_MS = 1_500L
        private val photos get() = args.getString("potoq.photos")?.toIntOrNull() ?: 40_000
        private val syncWaitSec get() = args.getString("potoq.syncWaitSec")?.toIntOrNull() ?: 90
        private var synced = false

        @JvmStatic
        @BeforeClass
        fun seed() {
            FakePhotos.seed(InstrumentationRegistry.getInstrumentation().context, photos)
        }

        @JvmStatic
        @AfterClass
        fun cleanUp() {
            if (args.getString("potoq.keepPhotos") == "true") return
            FakePhotos.clear(InstrumentationRegistry.getInstrumentation().context)
        }
    }
}

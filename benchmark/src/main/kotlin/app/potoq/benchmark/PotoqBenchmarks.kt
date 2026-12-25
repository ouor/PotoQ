package app.potoq.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N-02 등 성능 목표 측정(코어 C, M4). 대상: :app benchmark 변형(`app.potoq.bench`, 디버그 아님, 릴리스 코드).
 * - 준비: 시험 폴더에 가짜 사진 [PHOTOS] 장(기본 40,000, 인자 `potoq.photos`), 권한은 각 반복 준비 단계에서 `pm grant`.
 * - 끝: 가짜 사진 삭제(인자 `potoq.keepPhotos=true` 면 남긴다, 같은 날 반복 측정용).
 * - 기기에는 사용자 사진도 있을 수 있다: 이 테스트는 화면을 찍지 않고 프레임·시간 숫자만 남긴다(TEAM_RULES 개인정보).
 *
 * 실행: `ANDROID_SERIAL=<기기> ./gradlew :benchmark:connectedBenchmarkAndroidTest`
 * 결과: benchmark/build/outputs/connected_android_test_additional_output/ (JSON + perfetto 추적)
 */
@RunWith(AndroidJUnit4::class)
class PotoqBenchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test
    fun coldStart() = rule.measureRepeated(
        packageName = PACKAGE,
        compilationMode = COMPILATION,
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
        compilationMode = COMPILATION,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            grantPermissions()
            startActivityAndWait()
            waitForSyncOnce()
        },
    ) {
        val grid = waitForGrid()
        requireInFront()
        grid.setGestureMargin(device.displayWidth / 5)
        repeat(4) {
            requireInFront()
            grid.fling(Direction.DOWN)
            device.waitForIdle()
        }
        repeat(2) {
            requireInFront()
            grid.fling(Direction.UP)
            device.waitForIdle()
        }
    }

    @Test
    fun viewerOpen() = rule.measureRepeated(
        packageName = PACKAGE,
        compilationMode = COMPILATION,
        metrics = listOf(FrameTimingMetric()),
        iterations = 10,
        startupMode = StartupMode.WARM,
        setupBlock = {
            grantPermissions()
            startActivityAndWait()
            waitForSyncOnce()
        },
    ) {
        val grid = waitForGrid()
        val first = grid.findObject(By.clickable(true)) ?: error("no photo cell in the grid")
        requireInFront()
        first.click()
        device.waitForIdle()
        Thread.sleep(VIEWER_SETTLE_MS) // 원본 디코딩·전환이 끝날 때까지의 프레임을 함께 잰다
        requireInFront()
        device.pressBack()
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.grantPermissions() {
        for (p in PERMISSIONS) {
            val out = device.executeShellCommand("pm grant $PACKAGE $p").trim()
            check(out.isEmpty()) { "pm grant $p failed: $out" }
        }
    }

    /** 모든 조작 전에: 앞에 있는 앱이 측정 대상이 아니면 멈춘다(다른 앱·사용자 화면을 건드리지 않는다). */
    private fun MacrobenchmarkScope.requireInFront() {
        val front = device.currentPackageName
        check(front == PACKAGE) { "benchmark app not in front (front=$front)" }
    }

    private fun MacrobenchmarkScope.waitForGrid(): UiObject2 {
        check(device.wait(Until.hasObject(By.pkg(PACKAGE).scrollable(true)), GRID_TIMEOUT_MS)) { "photo grid did not appear" }
        return device.findObject(By.pkg(PACKAGE).scrollable(true))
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
        const val PACKAGE = "app.potoq.bench"

        /** GitHub 릴리스 APK 설치 직후와 같다(Play 클라우드 프로필·profileinstaller 없음). Baseline Profile 은 M4. */
        private val COMPILATION = CompilationMode.None()
        private const val GRID_TIMEOUT_MS = 30_000L
        private const val VIEWER_SETTLE_MS = 1_500L
        private val PERMISSIONS = listOf(
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.ACCESS_MEDIA_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
        )

        private val args get() = InstrumentationRegistry.getArguments()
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

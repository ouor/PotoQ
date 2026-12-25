package app.potoq.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/** 측정·프로필 생성이 함께 쓰는 대상 앱 조작. 모든 조작 전에 [requireInFront]. */
object BenchUi {
    const val PACKAGE = "com.ouor.potoq.bench"
    private const val GRID_TIMEOUT_MS = 30_000L
    private val PERMISSIONS = listOf(
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.ACCESS_MEDIA_LOCATION",
        "android.permission.POST_NOTIFICATIONS",
    )

    val args get() = InstrumentationRegistry.getArguments()

    /**
     * 인자 `potoq.compilation`: `none`(기본, 프로필 없이 설치 직후) | `partial`(앱에 든 Baseline Profile 을 설치한 상태,
     * GitHub 릴리스 APK + profileinstaller 가 백그라운드로 컴파일한 뒤와 같다. 프로필이 없으면 실패).
     */
    val compilation: CompilationMode
        get() = when (args.getString("potoq.compilation") ?: "none") {
            "partial" -> CompilationMode.Partial(BaselineProfileMode.Require)
            else -> CompilationMode.None()
        }

    fun MacrobenchmarkScope.grantPermissions() {
        for (p in PERMISSIONS) {
            val out = device.executeShellCommand("pm grant $PACKAGE $p").trim()
            check(out.isEmpty()) { "pm grant $p failed: $out" }
        }
    }

    /** 앞에 있는 앱이 측정 대상이 아니면 멈춘다(다른 앱·사용자 화면을 건드리지 않는다). */
    fun MacrobenchmarkScope.requireInFront() {
        val front = device.currentPackageName
        check(front == PACKAGE) { "benchmark app not in front (front=$front)" }
    }

    fun MacrobenchmarkScope.waitForGrid(): UiObject2 {
        check(device.wait(Until.hasObject(By.pkg(PACKAGE).scrollable(true)), GRID_TIMEOUT_MS)) { "photo grid did not appear" }
        return device.findObject(By.pkg(PACKAGE).scrollable(true))
    }

    fun MacrobenchmarkScope.flingGrid(down: Int, up: Int) {
        val grid = waitForGrid()
        requireInFront()
        grid.setGestureMargin(device.displayWidth / 5)
        repeat(down) {
            requireInFront()
            grid.fling(Direction.DOWN)
            device.waitForIdle()
        }
        repeat(up) {
            requireInFront()
            grid.fling(Direction.UP)
            device.waitForIdle()
        }
    }

    /**
     * 사진 칸 하나를 눌러 뷰어를 열고 [settleMs] 뒤 돌아온다. 그리드 맨 위에는 배너·오늘 고르기 칩 같은 눌리는 것이 있어
     * (UI-1 이 추적에서 확인) 정사각형이고 그리드 폭 절반보다 좁은 첫 칸을 고른다. 뷰어가 안 열리면 실패한다.
     */
    fun MacrobenchmarkScope.openViewerAndBack(settleMs: Long) {
        val grid = waitForGrid()
        val gridBounds = grid.visibleBounds
        val cell = grid.findObjects(By.clickable(true)).firstOrNull {
            val b = it.visibleBounds
            b.width() in 1 until gridBounds.width() / 2 && kotlin.math.abs(b.width() - b.height()) <= 4
        } ?: error("no photo cell in the grid")
        requireInFront()
        cell.click()
        device.waitForIdle()
        Thread.sleep(settleMs)
        requireInFront()
        val gridStillShown = device.findObjects(By.pkg(PACKAGE).scrollable(true)).any { it.visibleBounds == gridBounds }
        check(!gridStillShown) { "tap did not open the viewer" }
        device.pressBack()
        device.waitForIdle()
    }
}

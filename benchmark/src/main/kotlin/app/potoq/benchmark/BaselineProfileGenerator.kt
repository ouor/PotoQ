package app.potoq.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.benchmark.BenchUi.PACKAGE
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
 * Baseline Profile 생성(코어 C, M4): 시작 → 사진 그리드 스크롤 → 뷰어 열기. 가짜 사진 `potoq.photos` 장(기본 3,000)을
 * 시험 폴더에 넣고 끝나면 지운다. 화면은 찍지 않는다.
 *
 * 실행·반영: `./scripts/dev/baseline-profile.ps1` (이 테스트만 돌리고 결과를 app/src/main/baseline-prof.txt 로 복사).
 * 앱은 profileinstaller 로 GitHub 릴리스 APK 설치 뒤에도 이 프로필을 컴파일한다.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun startupGridViewer() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        grantPermissions()
        pressHome()
        startActivityAndWait()
        waitForGrid()
        flingGrid(down = 3, up = 1)
        openViewerAndBack(settleMs = 1_000)
    }

    companion object {
        private val photos get() = BenchUi.args.getString("potoq.photos")?.toIntOrNull() ?: 3_000

        @JvmStatic
        @BeforeClass
        fun seed() {
            FakePhotos.seed(InstrumentationRegistry.getInstrumentation().context, photos)
        }

        @JvmStatic
        @AfterClass
        fun cleanUp() {
            FakePhotos.clear(InstrumentationRegistry.getInstrumentation().context)
        }
    }
}

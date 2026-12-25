package app.potoq.feature.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** B-M7: 확대가 바뀌는 동안 % 표지가 화면에 보인다(사진 겹 위, 1초 뒤 사라짐). */
@RunWith(AndroidJUnit4::class)
class ZoomBadgeTest {
    @get:Rule val rule = createComposeRule()

    @Test fun badgeIsDisplayedWhileZoomChangesAndHidesAfter() {
        var percent by mutableStateOf<Int?>(null)
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                // 뷰어와 같은 순서: 화면 가득한 사진 겹 다음에 표지.
                Box(Modifier.fillMaxSize().background(Color.Black))
                ZoomBadge(percent, Modifier.align(Alignment.TopCenter))
            }
        }
        rule.onNodeWithTag(ZOOM_BADGE_TAG).assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        percent = 39
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag(ZOOM_BADGE_TAG).assertIsDisplayed().assertTextEquals("39%")
        percent = 100
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag(ZOOM_BADGE_TAG).assertIsDisplayed().assertTextEquals("100%")

        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithTag(ZOOM_BADGE_TAG).assertDoesNotExist()
    }
}

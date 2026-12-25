package app.potoq.feature.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.potoq.core.designsystem.PotoqTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-m26 회귀(543daa1): 글자 200%에서 "2장 · 756장 분석 전"이 "2징 · 7"로 잘렸다.
 * 화면 폭(360dp 폰)에서 두 조각이 모두 다 보이고, 어느 글자도 잘리지 않는다(넘치면 점 앞에서만 줄바꿈).
 */
@RunWith(AndroidJUnit4::class)
class ResultCountLineTest {
    @get:Rule val rule = createComposeRule()

    private fun show(fontScale: Float, count: Int, unanalyzed: Int) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                PotoqTheme {
                    Box(Modifier.width(360.dp)) {
                        ResultCountLine(count, unanalyzed, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    private fun SemanticsNodeInteraction.assertNotClipped() {
        assertIsDisplayed()
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        assertTrue("no text layout", action?.action?.invoke(results) == true)
        val layout = results.single()
        // 폭만 본다: hasVisualOverflow 는 테마 줄 높이 때문에 잘림이 없어도 켜진다(QA 451cba0, "81장" 1.0 에서도 실패).
        // 543daa1 회귀처럼 칸이 글자보다 좁으면 softWrap=false 글자는 폭이 넘친다.
        assertFalse("text wider than its box: ${layout.layoutInput.text}", layout.didOverflowWidth)
        assertTrue("one line only", layout.lineCount == 1)
    }

    @Test fun bothPiecesFitAtFontScale2() {
        show(2f, 2, 756)
        rule.onNodeWithTag(COUNT_TAG).assertNotClipped()
        rule.onNodeWithTag(UNANALYZED_TAG).assertNotClipped()
    }

    @Test fun largeNumbersFitAtFontScale2() {
        show(2f, 12_345, 26_000)
        rule.onNodeWithTag(COUNT_TAG).assertNotClipped()
        rule.onNodeWithTag(UNANALYZED_TAG).assertNotClipped()
    }

    @Test fun secondPieceHiddenWhenAllAnalysed() {
        show(1f, 81, 0)
        rule.onNodeWithTag(COUNT_TAG).assertNotClipped()
        rule.onNodeWithTag(UNANALYZED_TAG).assertDoesNotExist()
    }
}

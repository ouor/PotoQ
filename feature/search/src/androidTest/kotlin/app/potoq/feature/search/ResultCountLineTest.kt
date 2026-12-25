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

    /** [boxPx] 가 있으면 그 폭(px)의 칸, 없으면 360dp 폰 폭. */
    private fun show(fontScale: Float, count: Int, unanalyzed: Int, boxPx: Int? = null) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                PotoqTheme {
                    val width = boxPx?.let { with(LocalDensity.current) { it.toDp() } } ?: 360.dp
                    Box(Modifier.width(width)) {
                        ResultCountLine(count, unanalyzed, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        assertTrue("no text layout", action?.action?.invoke(results) == true)
        return results.single()
    }

    /**
     * 실제 글자 끝(getLineRight)이 칸 폭 안에 있는가. hasVisualOverflow(줄 높이)와 didOverflowWidth(softWrap=false 면
     * 문단을 무한 폭으로 놓아 늘 켜짐)는 잘림이 없어도 켜져서 쓸 수 없다(QA, 451cba0·baac6fe).
     */
    private fun TextLayoutResult.fitsWidth(): Boolean = lineCount == 1 && getLineRight(0) <= size.width + 0.5f

    private fun SemanticsNodeInteraction.assertNotClipped() {
        assertIsDisplayed()
        val layout = layout()
        assertTrue("text cut: ${layout.layoutInput.text} right=${layout.getLineRight(0)} box=${layout.size.width}", layout.fitsWidth())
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

    /** 검사가 회귀를 잡는지: 543daa1 처럼 113px 칸에 놓으면 둘째 조각이 잘린 것으로 나와야 한다. */
    @Test fun checkCatchesNarrowCellLike543daa1() {
        show(2f, 2, 756, boxPx = 113)
        val layout = rule.onNodeWithTag(UNANALYZED_TAG).layout()
        assertFalse("narrow cell should clip: right=${layout.getLineRight(0)} box=${layout.size.width}", layout.fitsWidth())
    }

    @Test fun secondPieceHiddenWhenAllAnalysed() {
        show(1f, 81, 0)
        rule.onNodeWithTag(COUNT_TAG).assertNotClipped()
        rule.onNodeWithTag(UNANALYZED_TAG).assertDoesNotExist()
    }
}

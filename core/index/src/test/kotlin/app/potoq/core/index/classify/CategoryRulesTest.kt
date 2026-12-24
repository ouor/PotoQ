package app.potoq.core.index.classify

import app.potoq.core.model.Category
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CategoryRulesTest {
    private val rules = CategoryRules()
    private fun probs(vararg p: Pair<Category, Float>) = mapOf(*p)

    @Test fun screenshotAppWins() {
        val r = rules.classify(ClassifyInput(true, "KakaoTalk", 0, probs(Category.SHOPPING_CAPTURE to 0.9f)))
        assertThat(r.category).isEqualTo(Category.CHAT_CAPTURE)
        assertThat(rules.classify(ClassifyInput(true, "Coupang", 0, emptyMap())).category).isEqualTo(Category.SHOPPING_CAPTURE)
    }

    @Test fun screenshotFallsBackToOther() {
        assertThat(rules.classify(ClassifyInput(true, null, 0, probs(Category.CHAT_CAPTURE to 0.1f))).category)
            .isEqualTo(Category.OTHER_SCREENSHOT)
        assertThat(rules.classify(ClassifyInput(true, null, 0, probs(Category.SHOPPING_CAPTURE to 0.5f))).category)
            .isEqualTo(Category.SHOPPING_CAPTURE)
    }

    @Test fun photoNeedsScoreLowerWhenTextHeavy() {
        val weak = probs(Category.RECEIPT_DOCUMENT to 0.15f)
        assertThat(rules.classify(ClassifyInput(false, null, 0, weak)).category).isNull()
        assertThat(rules.classify(ClassifyInput(false, null, 40, weak)).category).isEqualTo(Category.RECEIPT_DOCUMENT)
        // 사진은 대화·쇼핑 캡처가 될 수 없다
        assertThat(rules.classify(ClassifyInput(false, null, 0, probs(Category.CHAT_CAPTURE to 0.99f))).category).isNull()
    }
}

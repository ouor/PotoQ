package app.potoq.core.index.classify

import app.potoq.core.model.Category

/** 분류 입력. [probs] = 묶음별 SigLIP 확률(앙상블 벡터와 이미지 벡터, RankingConfig.probability). */
data class ClassifyInput(
    val isScreenshot: Boolean,
    val screenshotApp: String?,
    val ocrChars: Int,
    val probs: Map<Category, Float>,
)

data class ClassifyResult(val category: Category?, val score: Float)

/**
 * 자동 분류 규칙(A-03, ARCHITECTURE 2.5). 임계는 초기값이며 QA 세트로 조정한다.
 * - 스크린샷: 앱 이름(파일명 규칙) → 대화/쇼핑 → 점수 → 영수증·슬라이드 → 그 밖의 캡처.
 * - 사진: 영수증·서류 또는 슬라이드·메모만(점수, 글자가 많으면 낮은 임계).
 */
class CategoryRules(
    private val threshold: Float = 0.30f,
    private val textHeavyThreshold: Float = 0.10f,
    private val textHeavyChars: Int = 20,
) {
    fun classify(input: ClassifyInput): ClassifyResult {
        val p = input.probs
        fun pr(c: Category) = p[c] ?: 0f
        if (input.isScreenshot) {
            val app = input.screenshotApp?.lowercase().orEmpty()
            if (CHAT_APPS.any { it in app }) return ClassifyResult(Category.CHAT_CAPTURE, 1f)
            if (SHOP_APPS.any { it in app }) return ClassifyResult(Category.SHOPPING_CAPTURE, 1f)
            val best = listOf(Category.CHAT_CAPTURE, Category.SHOPPING_CAPTURE, Category.RECEIPT_DOCUMENT, Category.SLIDE_NOTE)
                .maxBy(::pr)
            if (pr(best) >= threshold) return ClassifyResult(best, pr(best))
            return ClassifyResult(Category.OTHER_SCREENSHOT, 1f - pr(best))
        }
        val cands = listOf(Category.RECEIPT_DOCUMENT, Category.SLIDE_NOTE)
        val best = cands.maxBy(::pr)
        val need = if (input.ocrChars >= textHeavyChars) textHeavyThreshold else threshold
        return if (pr(best) >= need) ClassifyResult(best, pr(best)) else ClassifyResult(null, pr(best))
    }

    companion object {
        /** 스크린샷 파일명·폴더에 남는 앱 이름(소문자 부분 일치). */
        val CHAT_APPS = listOf("kakaotalk", "카카오톡", "messages", "메시지", "telegram", "whatsapp", "line", "discord", "slack", "messenger")
        val SHOP_APPS = listOf("coupang", "쿠팡", "11st", "11번가", "gmarket", "g마켓", "auction", "musinsa", "무신사", "amazon", "aliexpress", "temu", "ssg", "kurly", "컬리", "smartstore", "zigzag", "ably", "에이블리")
    }
}

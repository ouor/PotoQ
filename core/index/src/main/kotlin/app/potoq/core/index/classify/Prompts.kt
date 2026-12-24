package app.potoq.core.index.classify

import app.potoq.core.model.Category

/**
 * 분류·글자성 프롬프트(ARCHITECTURE 2.4, 2.5 "자동 분류"). 프롬프트마다 텍스트 벡터를 만들고
 * 묶음별 평균(정규화) 벡터를 쓴다(앙상블). 목록이 바뀌면 [VERSION] 을 올린다(CLASSIFY·QUALITY 단계 버전에 반영).
 */
object Prompts {
    const val VERSION = 1

    /** 글자성(OCR 대상 선정, media_features.text_score). */
    val TEXTNESS = listOf(
        "a photo of a document",
        "a photo of a receipt",
        "a screenshot of a phone screen with text",
        "a photo of a page with printed text",
        "a photo of a sign with text",
    )

    val CATEGORY: Map<Category, List<String>> = mapOf(
        Category.RECEIPT_DOCUMENT to listOf(
            "a photo of a receipt", "a photo of a paper document", "a scanned document", "a photo of an invoice",
        ),
        Category.SLIDE_NOTE to listOf(
            "a photo of a presentation slide", "a photo of a whiteboard with writing", "a photo of handwritten notes",
            "a photo of a lecture screen",
        ),
        Category.CHAT_CAPTURE to listOf(
            "a screenshot of a chat conversation", "a screenshot of a messaging app", "a screenshot of text messages",
        ),
        Category.SHOPPING_CAPTURE to listOf(
            "a screenshot of an online shopping product page", "a screenshot of a product with a price",
            "a screenshot of a shopping cart",
        ),
    )

    /** 모든 프롬프트(한 번에 인코딩). */
    val ALL: List<String> get() = (TEXTNESS + CATEGORY.values.flatten()).distinct()
}

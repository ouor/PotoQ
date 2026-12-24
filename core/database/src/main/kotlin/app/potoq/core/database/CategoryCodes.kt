package app.potoq.core.database

import app.potoq.core.model.Category

/** 분류 저장 코드(`media_features.category`, `category_override.category`, 분류 앨범 `query_json`). 저장 형식이라 바꾸지 않는다. */
object CategoryCodes {
    fun of(category: Category): Int = when (category) {
        Category.RECEIPT_DOCUMENT -> 1
        Category.SLIDE_NOTE -> 2
        Category.CHAT_CAPTURE -> 3
        Category.SHOPPING_CAPTURE -> 4
        Category.OTHER_SCREENSHOT -> 5
    }

    fun toCategory(code: Int): Category? = Category.entries.firstOrNull { of(it) == code }
}

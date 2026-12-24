package app.potoq.core.ui.grid

/** 핀치 열 단계(DESIGN_SYSTEM 4.2). */
enum class GridStep(val columns: Int, val gap: Int, val monthly: Boolean = false) {
    LARGE(3, 2),
    DEFAULT(4, 2),
    SMALL(6, 1),
    MONTHLY(9, 1, monthly = true),
    ;

    fun zoomIn(): GridStep = entries.getOrElse(ordinal - 1) { this }
    fun zoomOut(): GridStep = entries.getOrElse(ordinal + 1) { this }

    companion object {
        /** 설정의 `gridColumns`/`monthlyGrid` 값으로. */
        fun from(columns: Int, monthly: Boolean): GridStep = when {
            monthly -> MONTHLY
            columns <= 3 -> LARGE
            columns >= 6 -> SMALL
            else -> DEFAULT
        }
    }
}

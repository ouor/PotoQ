package app.potoq.feature.viewer

/** 뷰어 확대 숫자(S2-52, 리뷰 9). 안드로이드 없이 시험한다. */
internal object ZoomMath {
    /** 원본 대비 배율 = 화면 위 긴 변(px) / 원본 긴 변(px). 모르거나 0이면 null. */
    fun originalScale(onScreenLongPx: Float, originalLongPx: Int?): Float? {
        if (originalLongPx == null || originalLongPx <= 0 || onScreenLongPx <= 0f || onScreenLongPx.isNaN()) return null
        return onScreenLongPx / originalLongPx
    }

    /** 표지 숫자(%): 확대 중이고 원본 대비 배율을 알 때만. */
    fun percent(zoomed: Boolean, originalScale: Float?): Int? =
        if (!zoomed || originalScale == null) null else Math.round(originalScale * 100f)

    /**
     * 맞춤 상태에서 두 번 탭할 확대 배수(맞춤 = 1). 원본 1:1 = 1 / 맞춤의 원본 배율.
     * 맞춤이 이미 원본 이상(작은 사진)이거나 원본을 모르면 2배. [max] 를 넘지 않는다.
     */
    fun doubleTapZoom(fitOriginalScale: Float?, max: Float): Float {
        val actual = fitOriginalScale?.takeIf { it > 0f }?.let { 1f / it }
        return (if (actual == null || actual <= 1.05f) 2f else actual).coerceAtMost(max)
    }
}

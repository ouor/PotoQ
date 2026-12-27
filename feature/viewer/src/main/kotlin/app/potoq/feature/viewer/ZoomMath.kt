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
}

/**
 * 두 번 탭 확대 단계(0.9.2). 모든 배율은 "맞춤(fit) = 1" 기준이다(telephoto 의 사용자 배율과 같다).
 * 맞춤 → 꽉 채움(cover) → 꽉 채움 × 2 → 맞춤. 사진 비율이 화면과 거의 같으면(cover < [SKIP_COVER_BELOW]) 꽉 채움은 건너뛴다.
 * 사진 크기(해상도)와 무관하게 비율만으로 정해지므로 모든 사진에서 같은 규칙이다.
 */
internal object ZoomSteps {
    /** 꽉 채움 배율이 이보다 작으면 맞춤과 거의 같아 단계에서 뺀다. */
    const val SKIP_COVER_BELOW = 1.2f

    /** 현재 배율이 단계보다 이만큼(비율) 작아야 그 단계로 "올라간다". 손가락 확대 뒤 거의 같은 배율을 한 단계로 친다. */
    private const val TOLERANCE = 0.02f

    /**
     * 맞춤 대비 꽉 채움 배율 = max(화면W/사진W, 화면H/사진H) / min(...). 사진 원본 크기든 맞춤 크기든 비율만 쓴다.
     * 크기를 모르면 1(맞춤과 같음).
     */
    fun coverRatio(contentW: Float, contentH: Float, viewportW: Float, viewportH: Float): Float {
        if (!(contentW > 0f && contentH > 0f && viewportW > 0f && viewportH > 0f)) return 1f
        val sx = viewportW / contentW
        val sy = viewportH / contentH
        return maxOf(sx, sy) / minOf(sx, sy)
    }

    /** 맞춤 위 단계들(오름차순). */
    fun levels(cover: Float): List<Float> {
        val c = cover.coerceAtLeast(1f)
        return if (c < SKIP_COVER_BELOW) listOf(2f * c) else listOf(c, 2f * c)
    }

    /** 두 번 탭했을 때 갈 배율. 지금 배율보다 큰 첫 단계, 없으면(이미 cover × 2 이상) 맞춤(1). */
    fun next(current: Float, cover: Float): Float =
        levels(cover).firstOrNull { it > current * (1f + TOLERANCE) } ?: 1f

    /** 최대 확대(맞춤 대비)가 적어도 이만큼은 되어야 한다: 마지막 단계에 조금 여유. */
    fun requiredMaxZoom(cover: Float): Float = levels(cover).last() * 1.05f
}

/** 동영상 화면 비율(0.9.2). 원본 비율을 지키고 화면 안에 맞춘다(위아래 또는 좌우 여백). */
internal object VideoFit {
    /**
     * 표시 비율(폭/높이). media3 [androidx.media3.common.VideoSize] 의 폭·높이·픽셀 비율을 받는다.
     * 회전: API 21+ 에서 디코더가 회전을 적용하고 폭·높이를 이미 돌려서 알려 준다(unappliedRotationDegrees 는 0).
     * 그래도 90·270 이 남아 있으면 폭·높이를 바꿔 계산한다. 모르면 null.
     */
    fun aspect(width: Int, height: Int, pixelWidthHeightRatio: Float = 1f, unappliedRotationDegrees: Int = 0): Float? {
        if (width <= 0 || height <= 0) return null
        val par = if (pixelWidthHeightRatio > 0f && pixelWidthHeightRatio.isFinite()) pixelWidthHeightRatio else 1f
        val a = width * par / height
        return if (Math.floorMod(unappliedRotationDegrees, 180) == 90) 1f / a else a
    }

    /** [aspect] 비율을 지키며 [boxW]×[boxH] 안에 들어가는 가장 큰 크기. */
    fun fit(aspect: Float, boxW: Float, boxH: Float): Pair<Float, Float> {
        if (!(aspect > 0f) || boxW <= 0f || boxH <= 0f) return boxW to boxH
        return if (boxW / boxH > aspect) (boxH * aspect) to boxH else boxW to (boxW / aspect)
    }
}

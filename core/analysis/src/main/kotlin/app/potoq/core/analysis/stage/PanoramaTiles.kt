package app.potoq.core.analysis.stage

import android.graphics.Bitmap
import app.potoq.core.media.decode.AndroidMediaDecoder

/**
 * 넓은 파노라마(긴 변/짧은 변 ≥ [MIN_ASPECT], S2-60): 224×224 로 찌그러뜨린 벡터 하나로는 사물이 납작해져 잘 안 잡힌다.
 * 찌그러뜨린 벡터(첫 벡터 = 대표, 비슷한 사진·분류·정리 묶음이 쓴다)에 더해 짧은 변 크기 정사각 조각 ceil(긴/짧은)개를
 * 고르게(겹침 포함) 잘라 조각마다 벡터를 만든다. 검색 점수 = 벡터 중 최댓값(동영상 장면과 같은 규칙).
 *
 * 조각 벡터는 [TILE_WEIGHT] 를 곱해 저장한다(점수 = 코사인 × 가중치). 조각은 사진 일부라 질의와 우연히 맞기 쉬워
 * 파노라마가 많은 갤러리에서 일반 사진을 밀어내는데, 가중치가 이를 막는다(tools/qa/coco_panorama.py, HIT10.md S2-60).
 * 일반 사진은 디코딩·분석 시간이 그대로다.
 */
internal object PanoramaTiles {
    const val MIN_ASPECT = 3

    /**
     * 조각 벡터에 곱하는 값(노름 = 이 값, 단위 벡터가 아니다 — QuantizedVector 가 허용하는 범위 안).
     * 정리 묶음의 중복 기준(CleanupGrouping.dupCosine 0.97)보다 낮아야 조각 하나로 중복이 되지 않는다(시험이 지킨다).
     * 바꾸면 이미 저장된 조각에는 반영되지 않는다: 다시 임베딩할 방법(표시 파일 이름 바꾸기 등)을 함께 정한다.
     */
    const val TILE_WEIGHT = 0.95f

    /** 조각 한 변을 이만큼 이상으로 디코딩한다(임베딩 축소와 같은 단계를 밟도록 224×2). */
    private const val TILE_MIN_SIDE = AndroidMediaDecoder.EMBED_SIDE * 2
    private const val DETAIL_CAP = 4096

    /** 아주 긴 띠(배너 등)는 조각 수를 여기서 멈춘다(사이가 조금 빈다). */
    const val MAX_TILES = 8

    fun isPanorama(width: Int, height: Int): Boolean {
        val short = minOf(width, height)
        return short > 0 && maxOf(width, height) >= MIN_ASPECT.toLong() * short
    }

    /** 조각을 만들 detail 비트맵의 긴 변: 짧은 변이 [TILE_MIN_SIDE] 이상 남게(원본보다 크게는 안 함). */
    fun detailMaxSide(width: Int, height: Int): Int {
        val short = minOf(width, height)
        val long = maxOf(width, height)
        val want = if (short <= TILE_MIN_SIDE) long else (long.toLong() * TILE_MIN_SIDE / short).toInt() + 1
        return want.coerceIn(64, DETAIL_CAP)
    }

    /** 긴 축 위 조각 시작점들(조각 한 변 = [short]). 양 끝 조각은 가장자리에 붙고 사이는 고르게. */
    fun offsets(long: Int, short: Int): IntArray {
        require(short in 1..long)
        val n = ((long + short - 1) / short).coerceAtMost(MAX_TILES)
        if (n == 1) return intArrayOf(0)
        return IntArray(n) { k -> Math.round(k.toDouble() * (long - short) / (n - 1)).toInt() }
    }

    /** [image] 의 조각들을 224×224 로. 호출한 쪽이 다 쓰면 recycle. */
    fun tiles(image: Bitmap): List<Bitmap> {
        val w = image.width
        val h = image.height
        val s = minOf(w, h)
        return offsets(maxOf(w, h), s).map { off ->
            val crop = if (w >= h) Bitmap.createBitmap(image, off, 0, s, s) else Bitmap.createBitmap(image, 0, off, s, s)
            toEmbedSize(crop).also { if (it !== crop && crop !== image) crop.recycle() }
        }
    }

    /** AndroidMediaDecoder.embedFrom 과 같은 절차: 짧은 변/2 ≥ 224 인 동안 1/2(필터) → 224×224. */
    private fun toEmbedSize(src: Bitmap): Bitmap {
        var cur = src
        repeat(AndroidMediaDecoder.embedHalvings(src.width, src.height)) {
            val next = Bitmap.createScaledBitmap(cur, (cur.width / 2).coerceAtLeast(1), (cur.height / 2).coerceAtLeast(1), true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        val side = AndroidMediaDecoder.EMBED_SIDE
        val out = Bitmap.createScaledBitmap(cur, side, side, true)
        if (cur !== src && cur !== out) cur.recycle()
        return out
    }

    fun weighted(v: FloatArray): FloatArray = FloatArray(v.size) { v[it] * TILE_WEIGHT }
}

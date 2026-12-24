package app.potoq.core.index.quality

import kotlin.math.max
import kotlin.math.sqrt

/**
 * 품질 특징(ARCHITECTURE 2.5 "흐림·실수", R-02·O-06 지각 해시). 입력은 ARGB 픽셀 배열이라 PC 테스트에서도 같은 코드.
 *
 * - [dHash]: 9×8 회색(영역 평균) 가로 이웃 비교 64bit.
 * - [sharpness]: 긴 변 [SHARP_SIDE] 로 줄인 회색의 4-이웃 라플라시안 분산(0..1 밝기 단위). 크기에 따라 값이 달라지므로
 *   언제나 같은 크기로 줄여서 잰다.
 * - [lumaMean]/[lumaStd]: 같은 회색의 평균·표준편차(0..1).
 */
object ImageQuality {
    const val SHARP_SIDE = 512

    data class Features(val dHash: Long, val sharpness: Float, val lumaMean: Float, val lumaStd: Float)

    fun compute(argb: IntArray, width: Int, height: Int): Features {
        val scale = SHARP_SIDE.toFloat() / max(width, height)
        val w = if (scale < 1f) max(1, (width * scale).toInt()) else width
        val h = if (scale < 1f) max(1, (height * scale).toInt()) else height
        val g = grayResize(argb, width, height, w, h)
        var sum = 0.0
        var sq = 0.0
        for (v in g) { sum += v; sq += v.toDouble() * v }
        val mean = sum / g.size
        val std = sqrt(max(0.0, sq / g.size - mean * mean))
        return Features(dHash(argb, width, height), laplacianVariance(g, w, h), mean.toFloat(), std.toFloat())
    }

    fun dHash(argb: IntArray, width: Int, height: Int): Long {
        val g = grayResize(argb, width, height, 9, 8)
        var bits = 0L
        var k = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            if (g[y * 9 + x] > g[y * 9 + x + 1]) bits = bits or (1L shl k)
            k++
        }
        return bits
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun laplacianVariance(g: FloatArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0
        var sq = 0.0
        var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val l = g[i - 1] + g[i + 1] + g[i - w] + g[i + w] - 4 * g[i]
            sum += l
            sq += l.toDouble() * l
            n++
        }
        val m = sum / n
        return (sq / n - m * m).toFloat()
    }

    /** 영역 평균 축소 + 회색(BT.601, 0..1). */
    fun grayResize(argb: IntArray, w: Int, h: Int, tw: Int, th: Int): FloatArray {
        val out = FloatArray(tw * th)
        for (ty in 0 until th) {
            val y0 = ty * h / th
            val y1 = max(y0 + 1, (ty + 1) * h / th)
            for (tx in 0 until tw) {
                val x0 = tx * w / tw
                val x1 = max(x0 + 1, (tx + 1) * w / tw)
                var s = 0f
                for (y in y0 until y1) for (x in x0 until x1) {
                    val p = argb[y * w + x]
                    s += 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
                }
                out[ty * tw + tx] = s / ((y1 - y0) * (x1 - x0) * 255f)
            }
        }
        return out
    }
}

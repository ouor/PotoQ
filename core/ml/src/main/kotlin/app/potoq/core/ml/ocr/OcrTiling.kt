package app.potoq.core.ml.ocr

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 긴 캡처(세로가 가로의 [TALL] 배 넘음)를 정사각형에 가까운 세로 조각으로 나눠 검출한다.
 * 한 장으로 960 에 맞추면 글자가 너무 작아져 검출이 안 되기 때문이다.
 * 조각은 [overlap] 만큼 겹치고, 줄은 중심이 그 조각의 "맡은 구간"에 있을 때만 남긴다(겹친 줄을 한 번만).
 * 겹침이 줄 높이보다 크면 경계에 걸린 줄도 어느 한 조각에는 온전히 들어간다.
 */
object OcrTiling {
    const val TALL = 1.5f

    /** 긴 캡처 디코딩 상한(긴 변). 이보다 길면 짧은 변이 줄어든다. */
    const val MAX_LONG_SIDE = 4096

    /** [y0, y1) 를 검출하고, 중심 y 가 [ownFrom, ownTo) 인 줄을 맡는다. */
    data class Tile(val y0: Int, val y1: Int, val ownFrom: Int, val ownTo: Int)

    fun tiles(w: Int, h: Int): List<Tile> {
        if (h <= w * TALL) return listOf(Tile(0, h, 0, h))
        val side = w
        val overlap = (side / 4).coerceAtLeast(1)
        val step = side - overlap
        val n = ceil((h - overlap).toDouble() / step).toInt().coerceAtLeast(1)
        // 마지막 조각이 아래 끝에 닿도록 보폭을 고르게 편다.
        val even = if (n == 1) 0.0 else (h - side).toDouble() / (n - 1)
        val starts = List(n) { (it * even).roundToInt().coerceIn(0, (h - side).coerceAtLeast(0)) }
        return starts.mapIndexed { i, y0 ->
            val y1 = (y0 + side).coerceAtMost(h)
            val from = if (i == 0) 0 else (starts[i - 1] + side + y0) / 2 // 앞 조각 끝과 이 조각 시작의 가운데
            val to = if (i == n - 1) h else (y0 + side + starts[i + 1]) / 2
            Tile(y0, y1, from, to)
        }
    }

    fun owns(t: Tile, q: DbPostprocess.Quad): Boolean {
        val cy = (q.pts[1] + q.pts[3] + q.pts[5] + q.pts[7]) / 4f
        return cy >= t.ownFrom && cy < t.ownTo
    }

    fun shifted(q: DbPostprocess.Quad, dy: Int) = DbPostprocess.Quad(FloatArray(8) { if (it % 2 == 1) q.pts[it] + dy else q.pts[it] }, q.score)
}

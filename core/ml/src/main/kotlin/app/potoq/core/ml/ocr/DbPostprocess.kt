package app.potoq.core.ml.ocr

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * PP-OCR det 후처리(PaddleOCR DBPostProcess 와 같은 상수·순서, ARCHITECTURE 2.4).
 * 확률 지도 → 임계 0.3 이진화 → 연결 요소 → 최소 넓이 사각형 → 상자 점수(사각형 안 평균 확률) ≥ 0.6
 * → unclip 1.5(사각형을 d = 넓이·1.5/둘레 만큼 사방으로 넓힘. pyclipper 둥근 오프셋 뒤 최소 사각형과 같다)
 * → 짧은 변 ≥ 5 → 읽기 순서 정렬.
 *
 * OpenCV 없이 순수 Kotlin(안드로이드 의존 없음, JVM 단위 시험).
 */
object DbPostprocess {
    const val THRESH = 0.3f
    const val BOX_THRESH = 0.6f
    const val UNCLIP_RATIO = 1.5f
    const val MIN_SIZE = 3f
    const val MAX_CANDIDATES = 1000

    /** 네 꼭짓점(tl, tr, br, bl)을 x0,y0,…,x3,y3 순서로. 좌표는 확률 지도 화소. */
    class Quad(val pts: FloatArray, val score: Float) {
        val width: Float get() = maxOf(dist(0, 1), dist(3, 2))
        val height: Float get() = maxOf(dist(0, 3), dist(1, 2))
        private fun dist(a: Int, b: Int) = hypot(pts[2 * a] - pts[2 * b], pts[2 * a + 1] - pts[2 * b + 1])
        fun scaled(s: Float) = Quad(FloatArray(8) { pts[it] / s }, score)
    }

    /**
     * @param prob 확률 지도(행 우선, 폭 [stride]).
     * @param w, h 그림이 차지한 영역(나머지는 패딩이라 보지 않는다).
     */
    fun boxes(prob: FloatArray, stride: Int, w: Int, h: Int): List<Quad> {
        val label = IntArray(w * h)
        val out = ArrayList<Quad>()
        val stack = IntArray(w * h)
        var next = 0
        for (start in 0 until w * h) {
            val sx = start % w
            val sy = start / w
            if (label[start] != 0 || prob[sy * stride + sx] <= THRESH) continue
            if (++next > MAX_CANDIDATES) break
            // 줄마다 최소·최대 x 만 모아 볼록 껍질 점으로 쓴다(연결 요소 전체 점과 같은 껍질).
            val minX = IntArray(h) { Int.MAX_VALUE }
            val maxX = IntArray(h) { -1 }
            var top = 0
            stack[top++] = start
            label[start] = next
            var count = 0
            while (top > 0) {
                val p = stack[--top]
                val x = p % w
                val y = p / w
                count++
                if (x < minX[y]) minX[y] = x
                if (x > maxX[y]) maxX[y] = x
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val q = ny * w + nx
                    if (label[q] == 0 && prob[ny * stride + nx] > THRESH) {
                        label[q] = next
                        stack[top++] = q
                    }
                }
            }
            if (count < 4) continue
            val pts = ArrayList<Float>()
            for (y in 0 until h) if (maxX[y] >= 0) {
                pts += minX[y].toFloat(); pts += y.toFloat()
                pts += maxX[y].toFloat(); pts += y.toFloat()
            }
            val rect = minAreaRect(convexHull(pts.toFloatArray())) ?: continue
            if (minOf(rect.w, rect.h) < MIN_SIZE) continue
            val score = meanInside(prob, stride, w, h, rect)
            if (score < BOX_THRESH) continue
            val d = rect.w * rect.h * UNCLIP_RATIO / (2 * (rect.w + rect.h))
            val grown = rect.copy(w = rect.w + 2 * d, h = rect.h + 2 * d)
            if (minOf(grown.w, grown.h) < MIN_SIZE + 2) continue
            out += Quad(clip(order(grown.corners()), w, h), score)
        }
        return readingOrder(out)
    }

    /** 회전 사각형: 중심, 폭(각도 방향), 높이, 각도(라디안). */
    data class Rect(val cx: Float, val cy: Float, val w: Float, val h: Float, val angle: Float) {
        fun corners(): FloatArray {
            val c = cos(angle)
            val s = sin(angle)
            val hw = w / 2
            val hh = h / 2
            val dx = floatArrayOf(-hw, hw, hw, -hw)
            val dy = floatArrayOf(-hh, -hh, hh, hh)
            return FloatArray(8) { i ->
                val k = i / 2
                if (i % 2 == 0) cx + dx[k] * c - dy[k] * s else cy + dx[k] * s + dy[k] * c
            }
        }
    }

    /** 단조 사슬 볼록 껍질. 입력 x,y 쌍. */
    internal fun convexHull(xy: FloatArray): FloatArray {
        val n = xy.size / 2
        val idx = (0 until n).sortedWith(compareBy({ xy[2 * it] }, { xy[2 * it + 1] }))
        fun cross(o: Int, a: Int, b: Int) =
            (xy[2 * a] - xy[2 * o]) * (xy[2 * b + 1] - xy[2 * o + 1]) - (xy[2 * a + 1] - xy[2 * o + 1]) * (xy[2 * b] - xy[2 * o])
        val hull = IntArray(2 * n)
        var k = 0
        for (i in idx) {
            while (k >= 2 && cross(hull[k - 2], hull[k - 1], i) <= 0) k--
            hull[k++] = i
        }
        val lower = k + 1
        for (j in idx.indices.reversed()) {
            val i = idx[j]
            while (k >= lower && cross(hull[k - 2], hull[k - 1], i) <= 0) k--
            hull[k++] = i
        }
        val m = (k - 1).coerceAtLeast(1)
        return FloatArray(2 * m) { xy[2 * hull[it / 2] + it % 2] }
    }

    /** 회전 캘리퍼스: 껍질 변 방향마다 투영 범위를 보고 넓이가 가장 작은 사각형. */
    internal fun minAreaRect(hull: FloatArray): Rect? {
        val n = hull.size / 2
        if (n < 2) return null
        var best: Rect? = null
        var bestArea = Float.MAX_VALUE
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ex = hull[2 * j] - hull[2 * i]
            val ey = hull[2 * j + 1] - hull[2 * i + 1]
            val len = hypot(ex, ey)
            if (len < 1e-6f) continue
            val ux = ex / len
            val uy = ey / len
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
            for (k in 0 until n) {
                val px = hull[2 * k]
                val py = hull[2 * k + 1]
                val u = px * ux + py * uy
                val v = -px * uy + py * ux
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
            // 화소 중심 점이라 실제 넓이는 한 화소씩 더 크다(OpenCV 윤곽 + minAreaRect 와 비슷한 크기).
            val w = maxU - minU + 1
            val h = maxV - minV + 1
            val area = w * h
            if (area < bestArea) {
                bestArea = area
                val cu = (minU + maxU) / 2
                val cv = (minV + maxV) / 2
                var angle = kotlin.math.atan2(uy, ux)
                var rw = w
                var rh = h
                // 글자 줄은 가로로 길다: 각도를 −45°..45° 로 맞추고 폭·높이를 바꾼다.
                while (angle > Math.PI / 4) { angle -= (Math.PI / 2).toFloat(); val t = rw; rw = rh; rh = t }
                while (angle < -Math.PI / 4) { angle += (Math.PI / 2).toFloat(); val t = rw; rw = rh; rh = t }
                best = Rect(cu * ux - cv * uy, cu * uy + cv * ux, rw, rh, angle)
            }
        }
        return best
    }

    private fun meanInside(prob: FloatArray, stride: Int, w: Int, h: Int, r: Rect): Float {
        val c = r.corners()
        val x0 = maxOf(0, kotlin.math.floor(minOf(c[0], c[2], c[4], c[6])).toInt())
        val x1 = minOf(w - 1, kotlin.math.ceil(maxOf(c[0], c[2], c[4], c[6])).toInt())
        val y0 = maxOf(0, kotlin.math.floor(minOf(c[1], c[3], c[5], c[7])).toInt())
        val y1 = minOf(h - 1, kotlin.math.ceil(maxOf(c[1], c[3], c[5], c[7])).toInt())
        val ca = cos(r.angle)
        val sa = sin(r.angle)
        var sum = 0.0
        var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val dx = x - r.cx
            val dy = y - r.cy
            if (abs(dx * ca + dy * sa) <= r.w / 2 && abs(-dx * sa + dy * ca) <= r.h / 2) {
                sum += prob[y * stride + x]
                n++
            }
        }
        return if (n == 0) 0f else (sum / n).toFloat()
    }

    /** PaddleOCR get_mini_boxes 순서: 왼쪽 두 점 중 위가 tl, 오른쪽 두 점 중 위가 tr. */
    private fun order(c: FloatArray): FloatArray {
        val ids = (0 until 4).sortedBy { c[2 * it] }
        val (l0, l1) = ids[0] to ids[1]
        val (r0, r1) = ids[2] to ids[3]
        val tl = if (c[2 * l0 + 1] <= c[2 * l1 + 1]) l0 else l1
        val bl = if (tl == l0) l1 else l0
        val tr = if (c[2 * r0 + 1] <= c[2 * r1 + 1]) r0 else r1
        val br = if (tr == r0) r1 else r0
        return floatArrayOf(c[2 * tl], c[2 * tl + 1], c[2 * tr], c[2 * tr + 1], c[2 * br], c[2 * br + 1], c[2 * bl], c[2 * bl + 1])
    }

    private fun clip(p: FloatArray, w: Int, h: Int) =
        FloatArray(8) { if (it % 2 == 0) p[it].coerceIn(0f, (w - 1).toFloat()) else p[it].coerceIn(0f, (h - 1).toFloat()) }

    /** PaddleOCR sorted_boxes: 위→아래, 같은 줄(Δy < 10)은 왼→오. */
    internal fun readingOrder(qs: List<Quad>): List<Quad> {
        val s = qs.sortedWith(compareBy({ it.pts[1] }, { it.pts[0] })).toMutableList()
        for (i in 0 until s.size - 1) {
            var j = i
            while (j >= 0 && abs(s[j + 1].pts[1] - s[j].pts[1]) < 10 && s[j + 1].pts[0] < s[j].pts[0]) {
                val t = s[j]; s[j] = s[j + 1]; s[j + 1] = t
                j--
            }
        }
        return s
    }
}

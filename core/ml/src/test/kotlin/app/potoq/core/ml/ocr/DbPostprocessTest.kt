package app.potoq.core.ml.ocr

import com.google.common.truth.Truth.assertThat
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Test

class DbPostprocessTest {
    private val w = 200
    private val h = 120

    private fun map(fill: (Int, Int) -> Boolean) = FloatArray(w * h) { i -> if (fill(i % w, i / w)) 0.9f else 0.05f }

    @Test fun twoLinesInReadingOrder() {
        val prob = map { x, y -> (y in 20..29 && x in 10..109) || (y in 60..71 && x in 30..179) }
        val q = DbPostprocess.boxes(prob, w, w, h)
        assertThat(q).hasSize(2)
        assertThat(q[0].pts[1]).isLessThan(q[1].pts[1])
        // unclip: 100x10 → d = 1000·1.5/220 ≈ 6.8 → 약 114x24
        assertThat(q[0].width).isWithin(2f).of(114.6f)
        assertThat(q[0].height).isWithin(2f).of(24.6f)
        assertThat(q[0].score).isGreaterThan(0.8f)
    }

    @Test fun rotatedLineKeepsAngle() {
        val a = Math.toRadians(10.0)
        val prob = map { x, y ->
            val dx = x - 100.0
            val dy = y - 60.0
            val u = dx * cos(a) + dy * sin(a)
            val v = -dx * sin(a) + dy * cos(a)
            kotlin.math.abs(u) <= 60 && kotlin.math.abs(v) <= 6
        }
        val q = DbPostprocess.boxes(prob, w, w, h).single()
        val angle = Math.toDegrees(kotlin.math.atan2((q.pts[3] - q.pts[1]).toDouble(), (q.pts[2] - q.pts[0]).toDouble()))
        assertThat(angle).isWithin(2.0).of(10.0)
    }

    @Test fun tinyOrFaintIgnored() {
        val prob = map { x, y -> x in 5..6 && y in 5..6 }
        assertThat(DbPostprocess.boxes(prob, w, w, h)).isEmpty()
        val faint = FloatArray(w * h) { i -> if (i / w in 40..60 && i % w in 20..120) 0.35f else 0f }
        assertThat(DbPostprocess.boxes(faint, w, w, h)).isEmpty() // 상자 점수 0.35 < 0.6
    }

    @Test fun mergeOverlap() {
        assertThat(OcrEngine.mergeOverlap("합계금액은", "금액은 48000원")).isEqualTo("합계금액은 48000원")
        assertThat(OcrEngine.mergeOverlap("abc", "xyz")).isEqualTo("abcxyz")
    }
}

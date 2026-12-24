package app.potoq.core.ml.util

import kotlin.math.sqrt

/** 작은 벡터 계산(순수 Kotlin, PC 테스트에서도 같은 코드). */
object Vectors {
    fun cosine(a: FloatArray, b: FloatArray): Double {
        require(a.size == b.size) { "size ${a.size} != ${b.size}" }
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i]
            na += a[i].toDouble() * a[i]
            nb += b[i].toDouble() * b[i]
        }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
    }

    fun l2Normalize(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x.toDouble() * x
        if (s == 0.0) return v
        val inv = (1.0 / sqrt(s)).toFloat()
        for (i in v.indices) v[i] *= inv
        return v
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** 여러 정규화 벡터의 평균 후 정규화(비슷한 사진 여러 장 기준, 프롬프트 앙상블). */
    fun meanNormalized(vs: List<FloatArray>): FloatArray {
        require(vs.isNotEmpty())
        val out = FloatArray(vs[0].size)
        for (v in vs) for (i in out.indices) out[i] += v[i]
        return l2Normalize(out)
    }
}

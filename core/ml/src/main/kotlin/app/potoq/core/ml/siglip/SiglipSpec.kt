package app.potoq.core.ml.siglip

import java.nio.ShortBuffer
import kotlin.math.sqrt

/**
 * SigLIP2(Qualcomm AI Hub siglip2 v0.70.0 w8a16) 입출력 상수. tools/model-bundle/potoq_bundle/common.py 와 같아야 한다.
 */
object SiglipSpec {
    const val DIM = 768
    const val TOKENS = 64
    const val IMAGE_SIZE = 224
    const val VOCAB = 256_000

    /** 출력 uint16 → 실수: (q - zp) · scale. */
    class QParams(val scale: Float, val zeroPoint: Int) {
        fun dequantize(src: ShortBuffer): FloatArray {
            val out = FloatArray(src.remaining())
            for (i in out.indices) out[i] = ((src.get(src.position() + i).toInt() and 0xFFFF) - zeroPoint) * scale
            return out
        }

        /** 실수로 바꾼 뒤 L2 정규화. */
        fun dequantizeNormalized(src: ShortBuffer): FloatArray {
            val v = dequantize(src)
            var s = 0.0
            for (x in v) s += x.toDouble() * x
            val inv = (1.0 / sqrt(s)).toFloat()
            for (i in v.indices) v[i] *= inv
            return v
        }
    }

    val IMAGE_OUT = QParams(1.1815085599664599e-05f, 17120)
    val TEXT_OUT = QParams(1.6052885257522576e-05f, 42156)

    /** SigLIP2 확률 상수(HF safetensors): p = sigmoid(LOGIT_SCALE · cos + LOGIT_BIAS). */
    const val LOGIT_SCALE = 112.669f
    const val LOGIT_BIAS = -16.7717f

}

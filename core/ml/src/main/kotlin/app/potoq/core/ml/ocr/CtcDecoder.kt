package app.potoq.core.ml.ocr

/**
 * CTC 탐욕 디코딩(PaddleOCR CTCLabelDecode 와 같은 규칙): 시점마다 argmax, 연속 중복 제거, 0(blank) 제외.
 * 클래스 k(≥1) = 사전 줄 k−1. 신뢰도 = 남은 글자 확률의 평균(모델 출력이 softmax 확률).
 */
class CtcDecoder(private val dictionary: List<String>) {
    data class Decoded(val text: String, val confidence: Float, val charSteps: IntArray)

    fun decode(probs: FloatArray, classes: Int): Decoded {
        val steps = probs.size / classes
        val sb = StringBuilder()
        var prev = -1
        var sum = 0f
        var n = 0
        val pos = ArrayList<Int>()
        for (t in 0 until steps) {
            var best = 0
            var bestP = probs[t * classes]
            val base = t * classes
            for (c in 1 until classes) {
                val p = probs[base + c]
                if (p > bestP) { bestP = p; best = c }
            }
            if (best != 0 && best != prev && best - 1 < dictionary.size) {
                sb.append(dictionary[best - 1])
                sum += bestP
                n++
                pos += t
            }
            prev = best
        }
        return Decoded(sb.toString(), if (n == 0) 0f else sum / n, pos.toIntArray())
    }
}

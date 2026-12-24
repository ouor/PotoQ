package app.potoq.core.ml.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import app.potoq.core.ml.runtime.TensorInput
import app.potoq.core.ml.runtime.TensorType
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * PP-OCRv5 입력 만들기. tools/model-bundle/potoq_bundle/prep.py 와 같은 식(채널 BGR 순서).
 * - det: 긴 변을 960 에 맞춰 축소·확대, 왼쪽 위에 놓고 나머지는 0(정규화 공간), (x/255 − mean)/std.
 * - rec: 높이 48 로 비율 유지 축소, 폭은 버킷까지, 나머지 0, (x/255 − 0.5)/0.5.
 */
object OcrPreprocess {
    const val DET_SIZE = 960
    const val REC_HEIGHT = 48
    const val REC_CLASSES = 11_947
    private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f) // B, G, R 채널 순서에 그대로
    private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** det 입력에서 원본 좌표 = det 좌표 / [scale]. */
    class DetInput(val tensor: TensorInput, val scale: Float)

    fun detInput(src: Bitmap): TensorInput = detInputScaled(src).tensor

    fun detInputScaled(src: Bitmap): DetInput {
        val scale = DET_SIZE.toFloat() / maxOf(src.width, src.height)
        val w = min(DET_SIZE, (src.width * scale).roundToInt().coerceAtLeast(1))
        val h = min(DET_SIZE, (src.height * scale).roundToInt().coerceAtLeast(1))
        val scaled = if (w == src.width && h == src.height) src else Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== src) scaled.recycle()
        val t = TensorInput.allocate(TensorType.FLOAT, 1, 3, DET_SIZE.toLong(), DET_SIZE.toLong())
        val fb = t.buffer.asFloatBuffer()
        val plane = DET_SIZE * DET_SIZE
        // 0 으로 채워진 상태(allocateDirect)에서 그림 영역만 쓴다.
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[y * w + x]
            val o = y * DET_SIZE + x
            fb.put(o, ((p and 0xFF) / 255f - DET_MEAN[0]) / DET_STD[0])                 // B
            fb.put(plane + o, (((p shr 8) and 0xFF) / 255f - DET_MEAN[1]) / DET_STD[1])  // G
            fb.put(2 * plane + o, (((p shr 16) and 0xFF) / 255f - DET_MEAN[2]) / DET_STD[2]) // R
        }
        return DetInput(t, w.toFloat() / src.width)
    }

    /** 한 줄 잘라낸 그림 → [1,3,48,bucket]. 반환 폭(내용이 차지한 열 수)은 [recContentWidth]. */
    fun recInputPadded(line: Bitmap, bucket: Int): TensorInput {
        val w = recContentWidth(line.width, line.height, bucket)
        val scaled = if (line.height == REC_HEIGHT && line.width == w) line else {
            val out = Bitmap.createBitmap(w, REC_HEIGHT, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(line, Matrix().apply { setScale(w.toFloat() / line.width, REC_HEIGHT.toFloat() / line.height) },
                Paint(Paint.FILTER_BITMAP_FLAG))
            out
        }
        val px = IntArray(w * REC_HEIGHT)
        scaled.getPixels(px, 0, w, 0, 0, w, REC_HEIGHT)
        if (scaled !== line) scaled.recycle()
        val t = TensorInput.allocate(TensorType.FLOAT, 1, 3, REC_HEIGHT.toLong(), bucket.toLong())
        val fb = t.buffer.asFloatBuffer()
        val plane = REC_HEIGHT * bucket
        for (y in 0 until REC_HEIGHT) for (x in 0 until w) {
            val p = px[y * w + x]
            val o = y * bucket + x
            fb.put(o, (p and 0xFF) / 127.5f - 1f)
            fb.put(plane + o, ((p shr 8) and 0xFF) / 127.5f - 1f)
            fb.put(2 * plane + o, ((p shr 16) and 0xFF) / 127.5f - 1f)
        }
        return t
    }

    fun recContentWidth(srcW: Int, srcH: Int, bucket: Int): Int =
        min(bucket, ceil(REC_HEIGHT.toDouble() * srcW / srcH.coerceAtLeast(1)).toInt().coerceAtLeast(1))
}

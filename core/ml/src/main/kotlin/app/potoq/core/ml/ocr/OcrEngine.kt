package app.potoq.core.ml.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import app.potoq.core.ml.runtime.ModelKind
import app.potoq.core.ml.runtime.OpenedSession
import app.potoq.core.ml.runtime.directBuffer
import app.potoq.core.ml.runtime.toArray
import app.potoq.core.model.ComputeBackend
import kotlin.math.ceil
import kotlin.math.roundToInt

/** NPU 호출 하나를 NPU 스레드에서 돌린다(ARCHITECTURE 12.2-5: 검출 조각 하나·줄 하나마다 따로). */
interface NpuCalls {
    suspend fun <T> call(block: () -> T): T

    /** 지금 스레드에서 바로(시험·이미 NPU 스레드일 때). */
    object Direct : NpuCalls {
        override suspend fun <T> call(block: () -> T): T = block()
    }
}

/** 한 줄 결과. [quad] = 원본 비트맵 좌표 네 점(tl, tr, br, bl). */
class OcrLine(val text: String, val confidence: Float, val quad: FloatArray)

/**
 * PP-OCRv5 det + korean rec(ARCHITECTURE 2.4). 세션: det 1개, rec 폭 버킷 3개(320/640/1280).
 * 긴 줄(1280 초과)은 겹치게 나눠 읽고 겹친 글자를 한 번만 남긴다. 신뢰도 0.5 미만 줄은 버린다(PaddleOCR drop_score).
 * 스레드 안전하지 않다: 한 번에 한 [read] 만. 세션 실행은 [NpuCalls] 로 NPU 스레드에 보내고, 자르기·전후처리는 부른 스레드에서 한다.
 */
class OcrEngine internal constructor(
    private val det: OpenedSession,
    private val recs: Map<Int, OpenedSession>,
    dictionary: List<String>,
) : AutoCloseable {
    val backend: ComputeBackend
        get() = if (det.backend == ComputeBackend.NPU && recs.values.all { it.backend == ComputeBackend.NPU }) ComputeBackend.NPU else ComputeBackend.CPU

    private val decoder = CtcDecoder(dictionary)
    private val detOut = directBuffer(OcrPreprocess.DET_SIZE * OcrPreprocess.DET_SIZE * 4)
    private val recOut = recs.keys.associateWith { directBuffer(4 * OcrPreprocess.REC_CLASSES * (it / 8 + 8)) }
    private val buckets = recs.keys.sorted()

    /**
     * [image] = 비율 유지 디코딩 결과(보통 긴 변 ≤ 960). 긴 캡처(세로 > 가로 × 1.5)는 세로 조각으로 나눠 검출한다([OcrTiling]).
     */
    suspend fun read(image: Bitmap, runConfig: Map<String, String> = emptyMap(), npu: NpuCalls = NpuCalls.Direct): List<OcrLine> {
        val tiles = OcrTiling.tiles(image.width, image.height)
        val quads = if (tiles.size == 1) {
            detect(image, runConfig, npu)
        } else {
            val all = ArrayList<DbPostprocess.Quad>()
            for (t in tiles) {
                val part = Bitmap.createBitmap(image, 0, t.y0, image.width, t.y1 - t.y0)
                try {
                    detect(part, runConfig, npu).map { OcrTiling.shifted(it, t.y0) }.filterTo(all) { OcrTiling.owns(t, it) }
                } finally {
                    if (part !== image) part.recycle()
                }
            }
            DbPostprocess.readingOrder(all)
        }
        val lines = ArrayList<OcrLine>(quads.size)
        for (q in quads) {
            val crop = crop(image, q) ?: continue
            val line = try { recognize(crop, runConfig, npu) } finally { crop.recycle() }
            if (line.text.isNotBlank() && line.confidence >= DROP_SCORE) lines += OcrLine(line.text, line.confidence, q.pts)
        }
        return lines
    }

    /** 한 장 검출 → [image] 좌표 상자(읽는 순서). */
    private suspend fun detect(image: Bitmap, runConfig: Map<String, String>, npu: NpuCalls): List<DbPostprocess.Quad> {
        val input = OcrPreprocess.detInputScaled(image)
        val prob = npu.call {
            det.session.run(listOf(input.tensor), detOut, runConfig)
            detOut.asFloatBuffer().toArray()
        }
        val w = (image.width * input.scale).roundToInt().coerceIn(1, OcrPreprocess.DET_SIZE)
        val h = (image.height * input.scale).roundToInt().coerceIn(1, OcrPreprocess.DET_SIZE)
        return DbPostprocess.boxes(prob, OcrPreprocess.DET_SIZE, w, h).map { it.scaled(input.scale) }
    }

    private suspend fun recognize(line: Bitmap, runConfig: Map<String, String>, npu: NpuCalls): CtcDecoder.Decoded {
        val need = ceil(OcrPreprocess.REC_HEIGHT.toDouble() * line.width / line.height).toInt()
        val max = buckets.last()
        if (need <= max) return recOne(line, buckets.first { it >= need }, runConfig, npu)
        // 1280 을 넘으면 원본 폭 기준으로 겹치게 나눈다(겹침 = 줄 높이 2배 ≈ 글자 두 개).
        val pieceW = line.width * max / need
        val overlap = (line.height * 2).coerceAtMost(pieceW / 4)
        val parts = ArrayList<CtcDecoder.Decoded>()
        var x = 0
        while (x < line.width) {
            val pw = minOf(pieceW, line.width - x)
            val piece = Bitmap.createBitmap(line, x, 0, pw, line.height)
            parts += try {
                val n = ceil(OcrPreprocess.REC_HEIGHT.toDouble() * pw / line.height).toInt()
                recOne(piece, buckets.first { it >= n.coerceAtMost(max) }, runConfig, npu)
            } finally {
                if (piece !== line) piece.recycle()
            }
            if (x + pw >= line.width) break
            x += pw - overlap
        }
        val text = parts.map { it.text }.reduce(::mergeOverlap)
        return CtcDecoder.Decoded(text, parts.map { it.confidence }.average().toFloat(), IntArray(0))
    }

    private suspend fun recOne(line: Bitmap, bucket: Int, runConfig: Map<String, String>, npu: NpuCalls): CtcDecoder.Decoded {
        val input = OcrPreprocess.recInputPadded(line, bucket)
        val out = recOut.getValue(bucket)
        val logits = npu.call {
            val bytes = recs.getValue(bucket).session.run(listOf(input), out, runConfig)
            out.asFloatBuffer().toArray(bytes / 4)
        }
        return decoder.decode(logits, OcrPreprocess.REC_CLASSES)
    }

    override fun close() {
        det.close()
        recs.values.forEach { it.close() }
    }

    companion object {
        const val DROP_SCORE = 0.5f
        val REC_BUCKETS = ModelKind.recBuckets

        /** 원근 보정 잘라내기. 세로가 긴 상자(높이 ≥ 1.5×폭)는 반시계 90° 회전(PaddleOCR get_rotate_crop_image). */
        internal fun crop(src: Bitmap, q: DbPostprocess.Quad): Bitmap? {
            val cw = q.width.roundToInt()
            val ch = q.height.roundToInt()
            if (cw < 2 || ch < 2) return null
            val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            val m = Matrix()
            val dst = floatArrayOf(0f, 0f, cw.toFloat(), 0f, cw.toFloat(), ch.toFloat(), 0f, ch.toFloat())
            if (!m.setPolyToPoly(q.pts, 0, dst, 0, 4)) {
                out.recycle()
                return null
            }
            Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
            if (ch >= cw * 1.5f) {
                val rot = Bitmap.createBitmap(out, 0, 0, cw, ch, Matrix().apply { postRotate(-90f) }, true)
                out.recycle()
                return rot
            }
            return out
        }

        /** 앞 조각 끝과 뒤 조각 앞이 겹친 글자(최대 6자)를 한 번만 남긴다. */
        internal fun mergeOverlap(a: String, b: String): String {
            for (k in minOf(6, a.length, b.length) downTo 1) if (a.endsWith(b.substring(0, k))) return a + b.substring(k)
            return a + b
        }
    }
}

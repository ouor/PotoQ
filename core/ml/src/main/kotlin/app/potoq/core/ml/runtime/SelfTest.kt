package app.potoq.core.ml.runtime

import android.graphics.BitmapFactory
import app.potoq.core.ml.ocr.CtcDecoder
import app.potoq.core.ml.ocr.OcrPreprocess
import app.potoq.core.ml.siglip.SiglipSpec
import app.potoq.core.ml.util.Vectors
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * NPU 자가 시험(ARCHITECTURE 2.1 3단계). 묶음 `selftest/` 의 기준 입력을 세션에 넣어 PC ORT CPU 기준 출력과 비교한다.
 * 파일 형식은 tools/model-bundle/build_bundle.py `make_selftest` 와 같다(little-endian raw).
 *
 * - IMAGE/TEXT: 출력(uint16 → 실수) 코사인.
 * - OCR_DET: 확률 지도 코사인.
 * - OCR_REC_320: 로짓 코사인. 640/1280: 같은 줄을 흰 여백으로 늘려 읽은 글자가 기준(320, PC)과 같으면 1.0.
 */
class SelfTest(private val dir: File, private val dictionary: List<String>?) {

    fun cosine(kind: ModelKind, session: NativeSession): Double = when (kind) {
        ModelKind.IMAGE -> uint16Model(session, "image_input.u16", longArrayOf(1, 3, 224, 224), "image_ref.u16", SiglipSpec.IMAGE_OUT)
        ModelKind.TEXT -> uint16Model(session, "text_embedding_q.u16", longArrayOf(1, 64, 768), "text_ref.u16", SiglipSpec.TEXT_OUT)
        ModelKind.OCR_DET -> {
            val bmp = BitmapFactory.decodeFile(File(dir, "ocr_det.png").path)
            val input = OcrPreprocess.detInput(bmp)
            bmp.recycle()
            val out = directBuffer(OcrPreprocess.DET_SIZE * OcrPreprocess.DET_SIZE * 4)
            session.run(listOf(input), out)
            Vectors.cosine(out.asFloatBuffer().toArray(), readFloats("ocr_det_ref.f32"))
        }
        ModelKind.OCR_REC_320, ModelKind.OCR_REC_640, ModelKind.OCR_REC_1280 -> rec(kind, session)
    }

    private fun rec(kind: ModelKind, session: NativeSession): Double {
        val width = kind.symbolicDims.getValue(ModelKind.REC_WIDTH).toInt()
        val bmp = BitmapFactory.decodeFile(File(dir, "ocr_rec.png").path)
        val input = OcrPreprocess.recInputPadded(bmp, width)
        bmp.recycle()
        val ref = readFloats("ocr_rec_ref.f32")
        val classes = OcrPreprocess.REC_CLASSES
        val out = directBuffer(4 * classes * (width / 8 + 8))
        val bytes = session.run(listOf(input), out)
        val logits = out.asFloatBuffer().toArray(bytes / 4)
        if (kind == ModelKind.OCR_REC_320) return Vectors.cosine(logits, ref)
        val dict = dictionary ?: return 1.0
        val want = CtcDecoder(dict).decode(ref, classes).text
        val got = CtcDecoder(dict).decode(logits, classes).text
        return if (got.trim() == want.trim()) 1.0 else 0.0
    }

    private fun uint16Model(s: NativeSession, input: String, shape: LongArray, ref: String, qp: SiglipSpec.QParams): Double {
        val inBuf = readDirect(input)
        val out = directBuffer(SiglipSpec.DIM * 2)
        s.run(listOf(TensorInput(inBuf, TensorType.UINT16, shape)), out)
        val got = qp.dequantize(out.asShortBuffer())
        val want = qp.dequantize(readDirect(ref).asShortBuffer())
        return Vectors.cosine(got, want)
    }

    private fun readDirect(name: String): ByteBuffer {
        val bytes = File(dir, name).readBytes()
        return directBuffer(bytes.size).put(bytes).also { it.flip() }
    }

    private fun readFloats(name: String): FloatArray =
        ByteBuffer.wrap(File(dir, name).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().toArray()
}

internal fun java.nio.FloatBuffer.toArray(n: Int = remaining()): FloatArray = FloatArray(n).also { get(it) }

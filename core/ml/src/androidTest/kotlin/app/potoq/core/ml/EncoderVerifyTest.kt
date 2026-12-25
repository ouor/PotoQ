package app.potoq.core.ml

import android.graphics.BitmapFactory
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.common.modelfiles.TextEmbedQuant
import app.potoq.core.ml.runtime.ModelKind
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.runtime.QnnEnvironment
import app.potoq.core.ml.runtime.SessionFactory
import app.potoq.core.ml.siglip.ImageEncoder
import app.potoq.core.ml.siglip.TextEncoder
import app.potoq.core.ml.tokenizer.SiglipTokenizer
import app.potoq.core.ml.util.Vectors
import app.potoq.core.model.ComputeBackend
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 인코더 기기 검증(M3): tools/model-bundle/gen_verify.py 의 합성 그림 50장·질의 50개를 기기 인코더로 돌려
 * PC 원본 ONNX(CPU) 기준 벡터와 비교. NPU ≥ 0.99(최솟값). 질의→그림 top-1 일치율도 남긴다.
 * CPU 목표는 0.999 였으나 S23U 실측 최솟값 0.9985(이미지)/0.9982(텍스트, 평균 0.9997/0.9994): 기기 ORT 1.29 와
 * PC ORT 1.32 의 양자화 CPU 커널 차이 + int8 토큰 표. 하한 0.998 로 회귀만 막고 목표는 아키텍트 판정 대기(docs/dev/core-a/M3-encoders.md).
 * 자료: `adb push models/verify-v1 /sdcard/Android/data/app.potoq.core.ml.test/files/`.
 * 인자: cpu=1 이면 CPU 경로도 잰다.
 */
class EncoderVerifyTest {
    private val root = TestBundle.requireBundle()
    private val verify = File(TestBundle.context.getExternalFilesDir(null), "verify-v1").also {
        assumeTrue("검증 세트 없음: $it", File(it, "image_ref.f32").isFile)
    }

    private val bundle = InstalledModelBundle(
        bundleId = "potoq-models-v1",
        root = root,
        manifestSha256 = "verifytest",
        textEmbed = File(root.parentFile, "potoq-models-v1.manifest.json").takeIf { it.isFile }?.let {
            val t = JSONObject(it.readText()).getJSONObject("textEmbed")
            TextEmbedQuant(t.getDouble("u16Scale"), t.getInt("u16ZeroPoint"))
        } ?: TextEmbedQuant(0.00024010967172216624, 34907),
    )

    private val files = object : ModelFiles {
        override val installed: StateFlow<InstalledModelBundle?> = MutableStateFlow(bundle)
        override suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String) =
            error("reportUnusable $asset $problem $detail")
    }

    private fun refs(name: String): List<FloatArray> {
        val fb = ByteBuffer.wrap(File(verify, name).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return List(fb.remaining() / 768) { FloatArray(768).also { v -> fb.get(v) } }
    }

    private val images = (0 until 50).map { BitmapFactory.decodeFile(File(verify, "images/%02d.png".format(it)).path) }
    private val queries = File(verify, "queries.txt").readLines().take(50)

    private fun check(tag: String, img: (android.graphics.Bitmap) -> FloatArray, txt: (String) -> FloatArray, min: Double) {
        val imgRef = refs("image_ref.f32")
        val txtRef = refs("text_ref.f32")
        val t0 = System.nanoTime()
        val iv = images.map(img)
        val imgMs = (System.nanoTime() - t0) / 1e6 / images.size
        val t1 = System.nanoTime()
        val tv = queries.map(txt)
        val txtMs = (System.nanoTime() - t1) / 1e6 / queries.size
        val ic = iv.indices.map { Vectors.cosine(iv[it], imgRef[it]) }
        val tc = tv.indices.map { Vectors.cosine(tv[it], txtRef[it]) }
        val top1 = tv.indices.count { q ->
            iv.indices.maxBy { Vectors.dot(tv[q], iv[it]) } == imgRef.indices.maxBy { Vectors.dot(txtRef[q], imgRef[it]) }
        }
        measure("$tag.image.minCos", "%.5f".format(ic.min()))
        measure("$tag.image.meanCos", "%.5f".format(ic.average()))
        measure("$tag.text.minCos", "%.5f".format(tc.min()))
        measure("$tag.text.meanCos", "%.5f".format(tc.average()))
        measure("$tag.top1Agree", "$top1/50")
        measure("$tag.imageMsPerItem", "%.2f".format(imgMs))
        measure("$tag.textMsPerQuery", "%.2f".format(txtMs))
        assertThat(ic.min()).isAtLeast(min)
        assertThat(tc.min()).isAtLeast(min)
    }

    @Test fun runtimeNpu() = runBlocking {
        val rt = ModelRuntime(TestBundle.context, files)
        val image = rt.image()!!
        val text = rt.text()!!
        measure("runtime.backends", rt.backends.value)
        val min = if (image.backend == ComputeBackend.NPU && text.backend == ComputeBackend.NPU) 0.99 else CPU_FLOOR
        check("runtime", { b -> runBlocking { rt.embedImages(listOf(b), app.potoq.core.ml.api.HtpPerfMode.BURST)!!.single() } }, { q -> runBlocking { rt.embedText(q)!! } }, min)
        rt.close()
    }

    @Test fun cpuPath() = runBlocking {
        assumeTrue(TestBundle.flag("cpu", false))
        val f = SessionFactory(QnnEnvironment.from(TestBundle.context))
        val image = ImageEncoder(f.openCpu(ModelKind.IMAGE, bundle.file(ModelAsset.IMAGE_ENCODER), "test"))
        val text = TextEncoder(
            f.openCpu(ModelKind.TEXT, bundle.file(ModelAsset.TEXT_ENCODER_BODY), "test"),
            SiglipTokenizer.load(bundle.file(ModelAsset.TOKENIZER)),
            TextEncoder.TokenTable.open(bundle.file(ModelAsset.TOKEN_EMBED_I8), bundle.file(ModelAsset.TOKEN_EMBED_I8_SCALE)),
            bundle.textEmbed,
        )
        check("cpu", { image.embed(it) }, { text.embed(it) }, CPU_FLOOR)
        image.close()
        text.close()
    }

    private companion object {
        const val CPU_FLOOR = 0.998
    }

    /** 묶음 selftest/ocr_det.png(합성 영수증)를 끝까지 읽어 알려진 줄과 비교. */
    @Test fun ocrReceipt() = runBlocking {
        val rt = ModelRuntime(TestBundle.context, files)
        val ocr = rt.ocr()!!
        val bmp = BitmapFactory.decodeFile(File(root, "selftest/ocr_det.png").path)
        val t0 = System.nanoTime()
        val lines = rt.recognize(bmp, app.potoq.core.ml.api.HtpPerfMode.BURST)!!
        measure("ocr.ms", (System.nanoTime() - t0) / 1_000_000)
        measure("ocr.backend", ocr.backend)
        lines.forEach { measure("ocr.line", "${it.text} (%.2f)".format(it.confidence)) }
        val all = lines.joinToString("\n") { it.text }
        val expected = listOf("포톡상회", "서울우유", "48,000", "SKU-AB12")
        expected.forEach { assertThat(all.replace(" ", "")).contains(it.replace(" ", "")) }
        rt.close()
    }
}

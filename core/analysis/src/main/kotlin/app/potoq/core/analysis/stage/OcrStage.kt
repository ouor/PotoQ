package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.OcrTextEntity
import app.potoq.core.index.text.TextNormalizer
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.ml.api.TextRecognizer
import app.potoq.core.ml.ocr.OcrLine
import app.potoq.core.ml.ocr.OcrTiling
import app.potoq.core.model.MediaKind
import javax.inject.Inject
import org.json.JSONArray
import org.json.JSONObject

/**
 * OCR(ARCHITECTURE 2.4): 대상 = 스크린샷 또는 글자성 ≥ [TEXT_TARGET_P]. 결과 = 줄 텍스트 + 상자(그림 대비 0..1 좌표)
 * + 정규화 문자열 + 2글자 조각 FTS. 대상이 아니면 NotApplicable(엔진이 버전을 기록해 다시 묻지 않는다).
 */
class OcrStage @Inject constructor(
    private val recognizer: TextRecognizer,
    private val model: ModelStatus,
    private val dao: IndexDao,
    private val buffer: FeatureBuffer,
) : AnalysisStage {
    private val meter = StageMeter("ocr")
    override val id = StageId.OCR
    override val version get() = StageVersions.ocr(model.bundleKey)
    override val order = 30
    override val dependsOn = setOf(StageId.QUALITY)

    @Volatile private var mode = HtpPerfMode.POWER_SAVER

    override fun decodeNeeds(media: PendingMedia): DecodeRequest? =
        if (media.ref.kind == MediaKind.VIDEO) null else DecodeRequest(embed = false, detailMaxSide = detailSide(media))

    /**
     * 긴 캡처(세로 > 가로 × 1.5)는 짧은 변이 960 정도 남게 크게 받는다(엔진이 세로 조각으로 나눠 검출). 상한 [OcrTiling.MAX_LONG_SIDE].
     * 캡처가 아닌 긴 사진은 글자 사진이 드물어 키우지 않는다.
     */
    private fun detailSide(media: PendingMedia): Int {
        val short = minOf(media.width, media.height)
        val long = maxOf(media.width, media.height)
        if (!media.isScreenshot || short <= 0 || media.height <= media.width * OcrTiling.TALL) return QualityStage.DETAIL_SIDE
        val keepShort = minOf(short, QualityStage.DETAIL_SIDE)
        return (long.toLong() * keepShort / short).toInt().coerceIn(QualityStage.DETAIL_SIDE, OcrTiling.MAX_LONG_SIDE)
    }

    override suspend fun open(profile: PerformanceProfile): StageReadiness {
        mode = profile.perfMode()
        val backend = recognizer.openOcr() ?: return StageReadiness.Unavailable("ocr model not ready")
        return StageReadiness.Ready(backend)
    }

    override suspend fun process(input: StageInput): StageOutcome = stageCatching(meter) {
        val media = input.media
        if (media.ref.kind == MediaKind.VIDEO) return@stageCatching StageOutcome.NotApplicable
        val pending = buffer.textScore(media.ref.id)
        val textScore = if (pending !== FeatureBuffer.Unknown) pending as Float? else dao.features(listOf(media.ref.id)).firstOrNull()?.textScore
        if (!media.isScreenshot && (textScore ?: 0f) < TEXT_TARGET_P) return@stageCatching StageOutcome.NotApplicable
        val bmp = input.image?.detail ?: return@stageCatching StageOutcome.Failed(false, "NO_BITMAP")
        val lines = recognizer.recognize(bmp, mode) ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        val backend = recognizer.openOcr() ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        val raw = lines.joinToString("\n") { it.text }
        val norm = TextNormalizer.normalize(raw)
        dao.putOcr(
            OcrTextEntity(media.ref.id, raw, norm, linesJson(lines, bmp.width, bmp.height), ENGINE_VERSION),
            TextNormalizer.gramsColumn(norm),
        )
        StageOutcome.Done(backend)
    }

    override suspend fun forget(mediaIds: List<Long>) {
        mediaIds.chunked(450).forEach { dao.forgetText(it) }
    }

    override suspend fun endBatch() = meter.flush()

    override suspend fun close() = recognizer.closeOcr()

    companion object {
        const val ENGINE_VERSION = 1

        /** 글자성 확률 하한(재현율 우선 초기값, QA 로 조정). p 0.05 ≈ 코사인 0.123. */
        const val TEXT_TARGET_P = 0.05f

        /** `[{"t":"…","c":0.97,"q":[x0,y0,…,x3,y3]}]`, 좌표는 그림 폭·높이 대비 0..1(회전 적용 후 기준). */
        fun linesJson(lines: List<OcrLine>, w: Int, h: Int): String = JSONArray().apply {
            for (l in lines) put(
                JSONObject()
                    .put("t", l.text)
                    .put("c", "%.3f".format(java.util.Locale.ROOT, l.confidence).toDouble())
                    .put("q", JSONArray().apply { l.quad.forEachIndexed { i, v -> put("%.4f".format(java.util.Locale.ROOT, v / if (i % 2 == 0) w else h).toDouble()) } }),
            )
        }.toString()
    }
}

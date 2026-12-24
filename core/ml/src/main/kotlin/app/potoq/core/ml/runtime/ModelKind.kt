package app.potoq.core.ml.runtime

import app.potoq.core.common.modelfiles.ModelAsset

/** OCR rec 폭 기호 차원. tools/model-bundle/potoq_bundle/common.py OCR_REC_WIDTH_DIM 과 같다. */
const val REC_WIDTH_DIM = "rec_width"

/** 정책 단위(RuntimePolicy 에서 NPU/CPU 를 고르는 묶음). ARCHITECTURE 2.1 "모델별 경로 선택". */
enum class ModelFamily { IMAGE, TEXT, OCR }

/**
 * ORT 세션 하나. OCR rec 은 폭 버킷마다 세션(컨텍스트)이 따로다(같은 ONNX, 기호 차원 `rec_width` 고정).
 *
 * @property symbolicDims 세션 옵션 `setSymbolicDimensionValue` 로 고정할 차원.
 * @property fp16 QNN `enable_htp_fp16_precision=1`(float 모델: OCR). SigLIP2 는 양자화 그대로.
 */
enum class ModelKind(
    val family: ModelFamily,
    val asset: ModelAsset,
    val cacheName: String,
    val symbolicDims: Map<String, Long> = emptyMap(),
    val fp16: Boolean = false,
) {
    IMAGE(ModelFamily.IMAGE, ModelAsset.IMAGE_ENCODER, "image"),
    TEXT(ModelFamily.TEXT, ModelAsset.TEXT_ENCODER_BODY, "text"),
    OCR_DET(ModelFamily.OCR, ModelAsset.OCR_DET, "ocr_det", fp16 = true),
    OCR_REC_320(ModelFamily.OCR, ModelAsset.OCR_REC_KOREAN, "ocr_rec_320", mapOf(REC_WIDTH_DIM to 320L), fp16 = true),
    OCR_REC_640(ModelFamily.OCR, ModelAsset.OCR_REC_KOREAN, "ocr_rec_640", mapOf(REC_WIDTH_DIM to 640L), fp16 = true),
    OCR_REC_1280(ModelFamily.OCR, ModelAsset.OCR_REC_KOREAN, "ocr_rec_1280", mapOf(REC_WIDTH_DIM to 1280L), fp16 = true),
    ;

    companion object {
        const val REC_WIDTH = REC_WIDTH_DIM
        val recBuckets = listOf(OCR_REC_320 to 320, OCR_REC_640 to 640, OCR_REC_1280 to 1280)
    }
}

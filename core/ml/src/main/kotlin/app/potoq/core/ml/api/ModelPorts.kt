package app.potoq.core.ml.api

import android.graphics.Bitmap
import app.potoq.core.ml.ocr.OcrLine
import app.potoq.core.model.ComputeBackend
import kotlinx.coroutines.flow.StateFlow

/*
 * :core:ml 공개 포트(ARCHITECTURE 12.2-2 r5). 바깥 모듈(core:index·core:data·core:analysis)은 이것만 주입한다.
 * 구현은 ModelRuntime(ORT+QNN) 하나. JVM 테스트는 가짜 포트를 쓴다.
 *
 * 공통 규칙
 * - null = 모델이 없거나 열 수 없다(설치 전·파일 손상).
 * - 실행 중 오류는 [app.potoq.core.ml.runtime.OrtNativeException] 으로 던진다. 구현은 그 묶음 세션을 닫아 다음 호출 때
 *   다시 만들고, 같은 묶음에서 두 번째 오류가 나면 CPU 로 바꾼다(2.1). 호출한 쪽은 "다시 시도할 수 있는 실패"로 다룬다.
 * - [Priority.QUERY] 는 사용자 질의(검색·비슷한 사진): 대기 중인 분석 호출보다 먼저 NPU 를 쓴다.
 * - 벡터는 L2 정규화된 768 실수 벡터(저장 때 VectorIndex 가 int8 로 바꾼다).
 */

/** NPU 성능 모드(QNN RunOptions `qnn.htp_perf_mode`). 분석 정책이 고르고, 검색 질의는 늘 [BURST]. */
enum class HtpPerfMode(val value: String) { BURST("burst"), HIGH_PERFORMANCE("high_performance"), POWER_SAVER("power_saver") }

/** NPU 큐 순서. */
enum class Priority { QUERY, ANALYSIS }

/** 모델 묶음 상태. */
interface ModelStatus {
    /** 설치된 묶음의 manifest 해시(없으면 null). 단계 버전·캐시 열쇠에 쓴다. */
    val bundleKey: String?

    /** 열린 묶음별 실제 경로("image"/"text"/"ocr"). */
    val backends: StateFlow<Map<String, ComputeBackend>>

    /** 세 묶음을 모두 열어 둔다(설치 직후 준비, 결과는 [backends]). */
    suspend fun warmUp()
}

interface ImageEmbedder {
    /** 열고 경로를 돌려준다. */
    suspend fun openImage(): ComputeBackend?

    /** 224×224 그림들 → 벡터. 그림 하나마다 NPU 호출 하나. */
    suspend fun embedImages(images: List<Bitmap>, mode: HtpPerfMode, priority: Priority = Priority.ANALYSIS): List<FloatArray>?

    suspend fun closeImage()
}

interface TextEmbedder {
    suspend fun openText(): ComputeBackend?

    suspend fun embedText(text: String, mode: HtpPerfMode = HtpPerfMode.BURST, priority: Priority = Priority.QUERY): FloatArray?
}

interface TextRecognizer {
    suspend fun openOcr(): ComputeBackend?

    /** 글자 줄(읽는 순서). 검출 조각·줄 인식이 각각 따로 NPU 호출이라 질의가 사이에 끼어든다(12.2-5). */
    suspend fun recognize(image: Bitmap, mode: HtpPerfMode): List<OcrLine>?

    suspend fun closeOcr()
}

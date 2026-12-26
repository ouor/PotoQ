package app.potoq.core.model

/** 분석 조건(X-02). 기본 [WHEN_CHARGING], 첫 실행에서 묻지 않는다. */
enum class AnalysisPolicy {
    /** 충전 중이면 전속력, 아니면 앱을 보고 있을 때만 천천히(배터리 30% 이상, 발열 정상). */
    WHEN_CHARGING,

    /** 충전 조건 없이 지금 전부(1회). */
    ALL_NOW,

    /** 일시정지. */
    PAUSED,
}

/** 실행 경로(2.1 NPU 판정). CPU 면 설정에 "느린 모드". */
enum class ComputeBackend { NPU, CPU }

/** 분석 중 단계(X-03). 이름 충돌을 피하려 코어 내부 `AnalysisStage`(A→C 경계)와 따로 둔다. */
enum class AnalysisStep { DECODE, EMBED, QUALITY, OCR, CLASSIFY, GROUP }

/** 쉬는 이유(배너 "분석 쉬는 중 62% · 발열"). */
enum class PauseReason {
    /** 발열(`THERMAL_STATUS_MODERATE` 이상). 식으면 자동 재개. */
    THERMAL,
    /** 배터리 온도 40°C 이상. */
    BATTERY_HOT,
    /** 충전 중이 아니고 배터리 30% 미만. */
    BATTERY_LOW,
    /** 사용자가 일시정지. */
    USER,
    /** 충전기를 기다림(앱이 안 보이고 충전 중 아님). */
    WAITING_FOR_CHARGER,
    /** 분석 파일(모델)이 아직 없음. */
    MODEL_NOT_READY,
    /** 사진 권한 없음. */
    NO_PERMISSION,
}

enum class AnalysisState {
    /** 분석할 것이 없음(전부 끝남). */
    IDLE,
    RUNNING,
    PAUSED,
}

/**
 * 분석 진행(X-03). 사진 탭 배너 "분석 62% · 2만 6천/4만 2천 · 25분", 찾기·정리 진행 칩, 설정이 같은 값을 쓴다.
 *
 * @property analyzed 의미 분석(EMBED)이 끝난 사진 수. 실패로 빠진 사진([failed])도 끝난 것으로 센다(100% 에 닿게).
 * @property total 분석 대상 전체(동영상 포함, 숨김·분석 제외 폴더 빼고).
 * @property step 지금 일하는 단계(IDLE 이면 null). 의미 분석이 끝나고 다른 단계가 남으면 그 단계.
 * @property stepDone [step] 단계의 끝난 수(분모는 [total]). EMBED 면 [analyzed] 와 같다.
 * @property failed 세 번 실패해 분석하지 못한 사진 수(설정 "분석 못 함").
 * @property pauseReason [state] 가 PAUSED 일 때만.
 * @property etaMs 최근 처리 속도로 추정한 남은 시간. 모르면 null.
 * @property justCompleted 방금 전부 끝났다 — "분석 준비 완료"를 한 번 보이고 사라지게 하는 신호.
 *   UI 가 보여준 뒤 `AnalysisRepository.acknowledgeCompletion()` 을 부른다.
 */
data class AnalysisStatus(
    val state: AnalysisState,
    val analyzed: Int,
    val total: Int,
    val step: AnalysisStep?,
    val pauseReason: PauseReason?,
    val backend: ComputeBackend,
    val charging: Boolean,
    val etaMs: Long?,
    val policy: AnalysisPolicy,
    val justCompleted: Boolean = false,
    val stepDone: Int = analyzed,
    val failed: Int = 0,
) {
    val coverage: AnalysisCoverage get() = AnalysisCoverage(analyzed, total)
    val fraction: Float get() = coverage.fraction

    /** 의미 분석 뒤 단계(품질·글자·분류)를 하는 중인가. 배너가 "글자 읽는 중 · 1,240 / 5,000" 으로 보인다. */
    val isLaterStep: Boolean get() = step != null && step != AnalysisStep.EMBED && step != AnalysisStep.DECODE

    /** 지금 단계의 진행(의미 분석이면 [fraction]). */
    val stepFraction: Float get() = if (isLaterStep) AnalysisCoverage(stepDone, total).fraction else fraction
}

/** 모델(분석 파일) 받기 실패 사유. */
enum class ModelFailReason {
    /** 연결 끊김(자동 재시도 3회 후). 받은 부분은 남아 이어받는다. */
    NETWORK,
    STORAGE_FULL,
    /** 해시 불일치가 재시도 후에도 계속됨("받은 파일이 손상됐어요"). */
    CORRUPTED,
    /** 허용 목록 밖 호스트로 리다이렉트됨. */
    HOST_NOT_ALLOWED,
    /** 시스템이 작업을 거부(UIDT 예약 실패 등). */
    SYSTEM_REJECTED,
    UNKNOWN,
}

/**
 * 모델(분석 파일) 상태(X-10, 2.8). 순서: NotInstalled → (WaitingForWifi) → Downloading → Verifying → Preparing → Ready.
 * 실패는 어느 단계에서나 [Failed] 로, "다시 시도"로 이어받는다.
 */
sealed interface ModelState {
    data object NotInstalled : ModelState

    /** "Wi-Fi 연결되면 받기"로 예약됨. */
    data class WaitingForWifi(val bytesDone: Long, val totalBytes: Long) : ModelState

    /** @property onMetered 모바일 데이터로 받는 중(사용자가 확인함). */
    data class Downloading(val bytesDone: Long, val totalBytes: Long, val etaMs: Long?, val onMetered: Boolean) : ModelState {
        val fraction: Float get() = if (totalBytes == 0L) 0f else bytesDone.toFloat() / totalBytes
    }

    /** 해시 확인·압축 풀기. */
    data class Verifying(val filesDone: Int, val filesTotal: Int) : ModelState

    /** 기기에서 준비(컨텍스트 컴파일 약 15초, 프롬프트 벡터). */
    data class Preparing(val stepsDone: Int, val stepsTotal: Int) : ModelState

    /**
     * @property backends 모델별 실행 경로("image","text","ocr"). 하나라도 CPU 면 "느린 모드".
     * @property manifestSha256 설치 때 확인한 manifest 의 SHA-256(소문자 16진수). 받기·adb 주입 모두 installed.json 에 남긴다.
     */
    data class Ready(
        val installedAt: Long,
        val bundleId: String,
        val backends: Map<String, ComputeBackend>,
        val manifestSha256: String,
    ) : ModelState {
        val slowMode: Boolean get() = backends.values.any { it == ComputeBackend.CPU }
    }

    data class Failed(val reason: ModelFailReason, val bytesDone: Long, val totalBytes: Long) : ModelState

    /** 사용자가 받기를 멈춤. 받은 부분은 남아 있고 start() 가 이어 받는다(받은 것이 없으면 NotInstalled). */
    data class Paused(val bytesDone: Long, val totalBytes: Long) : ModelState {
        val fraction: Float get() = if (totalBytes == 0L) 0f else bytesDone.toFloat() / totalBytes
    }
}

/**
 * 받기 전 보여줄 크기(2.2, 팀장 판정 Q-A2): 받는 양 약 370 MB, 설치 후 약 620 MB.
 * [enoughSpace] = 남은 공간 ≥ 설치 후 크기 × 2.
 */
data class ModelRequirements(
    val downloadBytes: Long,
    val installedBytes: Long,
    val freeBytes: Long,
    val source: ModelSource = ModelSource.NONE,
) {
    val enoughSpace: Boolean get() = freeBytes >= installedBytes * 2
}

/**
 * 분석 파일을 받는 곳(2B-17). 받기 화면의 호스트 한 줄, 설정 › 분석 파일 상세의 해시·판.
 *
 * @property host 받기의 첫 요청이 가는 호스트("github.com"). 네트워크 기록 첫 줄의 호스트와 같다.
 * @property redirectHosts 거기서 리다이렉트로 갈 수 있는 호스트(허용 목록의 나머지).
 * @property version 릴리스 판("models-v1").
 * @property sha256 [checksums] 글의 SHA-256(소문자 64자). 릴리스의 SHA256SUMS 에 `sha256sum` 을 돌린 값과 같다.
 * @property checksums 받는 파일마다 `<sha256>  <파일 이름>` 한 줄, 이름순. 받은 파일들에 `sha256sum` 을 돌린 출력과 같다.
 */
data class ModelSource(
    val host: String,
    val redirectHosts: List<String>,
    val version: String,
    val sha256: String,
    val checksums: String,
) {
    companion object {
        /** 묶음이 정해지지 않음(미리보기·시험). */
        val NONE = ModelSource("", emptyList(), "", "", "")
    }
}

/** 기능별 준비 상태("준비 중" 표시 근거). */
enum class FeatureState {
    /** 쓸 수 있고 분석도 끝났다. */
    READY,

    /** 쓸 수 있지만 분석이 덜 끝나 결과 범위가 제한된다(진행 칩). */
    PARTIAL,

    /** 분석 파일(모델)이 없거나 받는 중/준비 중. 버튼은 숨기지 않고 상태만 보인다(X-10). */
    NEEDS_MODEL,
}

/**
 * @property coverage 이미지 의미 분석 범위. [ocr] 는 글자 인식 범위로 따로 따라간다(2.7).
 */
data class Features(
    val textSearch: FeatureState,
    val ocrSearch: FeatureState,
    val similar: FeatureState,
    val categories: FeatureState,
    val cleanup: FeatureState,
    val coverage: AnalysisCoverage,
    val ocrCoverage: AnalysisCoverage,
)

package app.potoq.core.analysis.api

import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodedImage
import app.potoq.core.media.boundary.VideoFrame
import app.potoq.core.model.AnalysisStep
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource

/*
 * 경계 인터페이스 MediaAnalyzer / AnalysisStage (코어 A → 코어 C). ARCHITECTURE 7장 "경계 인터페이스", 2.7.
 *
 * - 엔진(코어 C, `app.potoq.core.analysis.engine`): 큐 조회(DB), 디코딩 1회(MediaDecoder), 단계 호출 순서,
 *   단계 버전 기록(`analysis` 테이블), 발열·배터리·속도 정책, 실행기(앱 안·WorkManager), 진행률.
 * - 단계(코어 A, `app.potoq.core.analysis.stage` 패키지에 구현): 임베딩, 품질(선명도·지각 해시), OCR, 분류.
 *   결과는 각 단계가 자기 테이블(vector_slot·벡터 파일, media_features, ocr_text, search_fts)에 직접 쓴다.
 * - "MediaAnalyzer" = Hilt 로 모은 `Set<AnalysisStage>` + `Set<PostBatchStage>`. 엔진이 [AnalysisStage.order] 로 정렬한다.
 *   등록: `@Binds @IntoSet abstract fun embed(s: EmbedStage): AnalysisStage`.
 * - 이 파일을 바꾸려면 코어 A·C 합의 + 아키텍트 확인.
 */

/** 단계 식별자. DB `analysis` 의 단계별 버전 열과 1:1(이름이 열 접두어). */
enum class StageId(val step: AnalysisStep) {
    EMBED(AnalysisStep.EMBED),
    QUALITY(AnalysisStep.QUALITY),
    OCR(AnalysisStep.OCR),
    CLASSIFY(AnalysisStep.CLASSIFY),
}

/** 엔진이 단계에 알려주는 분석 대상 요약(DB `media` 에서 읽은 값). */
data class PendingMedia(
    val ref: MediaRef,
    val sortKey: Long,
    val dayKey: Int,
    val mime: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val source: MediaSource,
    val isScreenshot: Boolean,
    val screenshotApp: String?,
)

/**
 * 단계가 쓸 입력. 엔진이 그 사진에 돌릴 단계들의 [AnalysisStage.decodeNeeds] 를 합쳐 한 번 디코딩한 결과다.
 * 비트맵은 엔진 소유 — 단계는 [process] 안에서만 쓰고 보관·recycle 하지 않는다.
 *
 * @property image 사진이면 디코딩 결과, 동영상이면 null.
 * @property frames 동영상이면 대표 장면(보통 3장), 사진이면 빈 목록.
 */
class StageInput(
    val media: PendingMedia,
    val image: DecodedImage?,
    val frames: List<VideoFrame>,
)

/** 실행 속도 등급. 엔진이 정책으로 고르고, 단계는 NPU 성능 모드에 반영한다(2.1 RunOptions `qnn.htp_perf_mode`). */
enum class PerformanceProfile {
    /** 앱을 보는 동안 천천히(배터리): power_saver. */
    BACKGROUND_SLOW,

    /** 충전 중: high_performance. */
    CHARGING,
}

sealed interface StageOutcome {
    /** 결과를 저장했다. [backend] 는 실제로 쓴 경로(벡터 `backend` 기록, 2.1). */
    data class Done(val backend: ComputeBackend) : StageOutcome

    /** 이 사진은 이 단계 대상이 아니다(예: OCR 대상 아님). 엔진은 버전을 기록해 다시 묻지 않는다. */
    data object NotApplicable : StageOutcome

    /**
     * 실패. [retryable] = 일시 오류(NPU 재시작 등) → 다음 배치에서 다시. false → fail_count 증가, 3회면 건너뜀.
     */
    data class Failed(val retryable: Boolean, val detail: String) : StageOutcome
}

/** [AnalysisStage.open] 결과. */
sealed interface StageReadiness {
    data class Ready(val backend: ComputeBackend) : StageReadiness

    /** 모델이 없거나(ModelFiles.installed == null) 준비 실패. 엔진은 이 단계를 건너뛰고 상태를 MODEL_NOT_READY 로. */
    data class Unavailable(val detail: String) : StageReadiness
}

interface AnalysisStage {
    val id: StageId

    /**
     * 단계 버전. 로직·모델·임계가 바뀌어 다시 계산해야 하면 올린다. DB 의 기록 버전보다 크면 다시 대상이 된다.
     * (예: 묶음 버전을 올리면 EMBED 만, OCR 모델을 바꾸면 OCR 만 다시.)
     */
    val version: Int

    /** 실행 순서(작을수록 먼저). 기준: EMBED 10, QUALITY 20, OCR 30, CLASSIFY 40. CLASSIFY 는 앞 단계 결과를 읽는다. */
    val order: Int

    /** 앞에 끝나 있어야 하는 단계. 엔진은 이것이 현재 버전으로 끝난 사진만 이 단계에 준다. */
    val dependsOn: Set<StageId>

    /**
     * 이 사진에 필요한 디코딩. null = 디코딩 불필요(앞 단계 결과만 쓰는 경우) 또는 대상 아님을 이미 안다.
     * DB 조회 없이 [media] 만으로 빨리 답해야 한다(배치마다 사진 수만큼 불린다).
     */
    fun decodeNeeds(media: PendingMedia): DecodeRequest?

    /**
     * 세션 준비(모델 로드·컨텍스트 캐시). 배치 시작 전에 엔진이 부른다. 이미 열려 있으면 바로 돌아온다.
     * 스레드: main-safe(내부에서 NPU 전용 디스패처). 첫 컴파일이면 수 초 걸릴 수 있다.
     */
    suspend fun open(profile: PerformanceProfile): StageReadiness

    /**
     * 한 장 처리하고 결과를 **멱등하게** 저장한다(같은 사진을 다시 처리해도 결과가 하나만 남게 upsert).
     * 엔진은 [StageOutcome.Done]/[StageOutcome.NotApplicable] 를 받은 뒤 같은 배치 트랜잭션에서 버전을 기록하므로,
     * 그 사이에 앱이 죽으면 이 단계가 다시 불릴 수 있다.
     * 취소(코루틴 cancel)를 지켜야 한다. 예외를 던지지 말고 [StageOutcome.Failed] 로 돌려준다.
     */
    suspend fun process(input: StageInput): StageOutcome

    /**
     * 사진이 지워지거나 내용이 바뀌어 결과를 버려야 할 때(엔진이 MediaChangeEvents 를 받고 부른다).
     * 벡터 slot 해제, OCR·FTS 행 삭제 등. 멱등.
     */
    suspend fun forget(mediaIds: List<Long>)

    /**
     * 배치 끝: 모아 둔 결과를 한 번에 쓴다(변경 알림을 배치당 한 번으로). 엔진이 장부 기록 **직전에**, 멈춤 요청으로
     * 일찍 끝난 배치에서도 부른다. 예외를 던지면 엔진은 그 배치를 장부에 기록하지 않는다(다음 배치가 다시 한다).
     */
    suspend fun endBatch() = Unit

    /** 세션 해제(앱이 백그라운드로 가고 일정 시간 지남, 워커 종료). 다시 [open] 할 수 있어야 한다. */
    suspend fun close()
}

/**
 * 배치가 커밋된 뒤 도는 후처리(코어 A): 비슷한 컷 묶음·중복 묶음 갱신, 자동 앨범 물질화, 장소 후보 갱신.
 * [changedDayKeys] = 이번 배치에서 결과가 바뀐 날짜(그 구간만 다시 계산한다, 2.5).
 */
interface PostBatchStage {
    val name: String

    suspend fun afterBatch(changedDayKeys: Set<Int>)
}

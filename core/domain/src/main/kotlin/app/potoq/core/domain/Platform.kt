package app.potoq.core.domain

import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.Features
import app.potoq.core.model.ModelRequirements
import app.potoq.core.model.ModelState
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.Settings
import app.potoq.core.model.StorageUsage
import kotlinx.coroutines.flow.Flow

/** 백그라운드 분석(X-01~X-03, ADR-0008). 사진 탭 배너, 찾기·정리 진행 칩, 설정 › 사진 분석. */
interface AnalysisRepository {
    /**
     * 진행 상태. 진행 중에는 최대 초당 1번 방출(장마다 방출하지 않는다), 상태·사유가 바뀌면 즉시.
     * 모델이 없으면 `PAUSED` + `MODEL_NOT_READY`.
     */
    fun status(): Flow<AnalysisStatus>

    /** 분석 조건(X-02). 설정에 저장되고 실행기 예약을 바꾼다. ALL_NOW 는 충전 조건 없이 1회. */
    suspend fun setPolicy(policy: AnalysisPolicy)

    /** = setPolicy(PAUSED) 의 단축. 진행 중 배치는 끝까지 저장하고 멈춘다(1 s 이내). */
    suspend fun pause()

    /** 일시정지 전 조건으로 되돌린다(기본 WHEN_CHARGING). */
    suspend fun resume()

    /** = setPolicy(ALL_NOW). */
    suspend fun analyzeAllNow()

    /** "분석 준비 완료" 표시를 봤다 — `justCompleted` 를 내린다. */
    suspend fun acknowledgeCompletion()

    /** 분석 결과 지우기(X-04). 사용자 데이터(앨범·메모·바구니)는 그대로, 파생 데이터만 지우고 처음부터 다시. */
    suspend fun clearAll()

    /**
     * 분석할 폴더(설정 › 분석할 폴더, 0.9.0). 바로 저장한다. 끄면 그 폴더 사진을 찾기·비슷한 사진·정리·분류 앨범·검색 저장 앨범·진행률에서
     * 숨기고 새로 분석하지 않는다(사진 탭·폴더·내 앨범·뷰어에는 그대로). 0.9.2: 이미 분석한 결과는 지우지 않으므로 켜면 바로 다시 보이고,
     * 한 번도 분석하지 않은 사진만 분석한다. 폴더 목록과 현재 값은 `LibraryRepository.folders()` 의 `isAnalysisExcluded`.
     */
    suspend fun setFolderAnalyzed(bucketId: Long, analyzed: Boolean)
}

/**
 * 모델(분석 파일) 받기(X-10, 2.8). 모델이 없어도 다른 기능은 모두 정상이다.
 * 네트워크는 이 동작에서만 쓰인다(ADR-0007).
 */
interface ModelRepository {
    /** 현재 상태. 받는 중에는 최대 초당 2번 방출. */
    fun state(): Flow<ModelState>

    /** 받기 전 보여줄 크기와 남은 공간. 10 ms 이내(파일 시스템 조회). */
    suspend fun requirements(): ModelRequirements

    /**
     * 받기 시작. 사용자 버튼 동작 직후(앱이 보일 때)만 부른다(UIDT 예약 조건).
     * [allowMetered] = false 면 Wi-Fi 가 될 때까지 [ModelState.WaitingForWifi].
     * 알림 권한 요청은 UI 가 먼저(시스템 대화상자). 공간 부족이면 Failed(STORAGE_FULL).
     * 이미 받는 중·준비 완료면 Done(아무것도 안 함).
     */
    suspend fun start(allowMetered: Boolean): ActionResult

    /** 받기 취소. 받은 부분은 남겨 다음에 이어받는다. */
    suspend fun cancel()

    /** 설치된 모델을 지우고 처음부터(설정 › 다시 받기). 분석 결과는 같은 모델이면 유지. */
    suspend fun redownload(allowMetered: Boolean): ActionResult
}

/** 기능별 준비 상태. 모든 탭의 "준비 중" 표시 근거. 모델 상태 + 분석 범위에서 계산. */
interface FeatureAvailability {
    fun state(): Flow<Features>
}

/** 네트워크 사용 기록(X-09). 기록은 `:core:download` 만 쓴다. 최근순. */
interface NetworkLogRepository {
    fun entries(): Flow<List<NetworkLogEntry>>

    /** 보낸 바이트 합(개인정보 화면 "보낸 데이터 0바이트" 행). 요청 헤더 크기만 합산. */
    fun totalBytesSent(): Flow<Long>
}

/** 앱 설정(SC-14, DataStore). */
interface SettingsRepository {
    fun settings(): Flow<Settings>

    /** 원자적 갱신. 저장이 끝나면 돌아온다. [Settings.saveSearchHistory] 를 끄면 저장된 검색 기록도 지운다. */
    suspend fun update(transform: (Settings) -> Settings)

    /**
     * 최근 검색 저장 켜기·끄기(S2-41, 2B-14). 끄면 저장된 기록을 모두 지우고 지운 개수를 돌려준다("최근 검색 N개 지움").
     * 켜기·이미 꺼짐은 0. 다시 켜도 지운 기록은 돌아오지 않는다.
     */
    suspend fun setSaveSearchHistory(on: Boolean): Int
}

/** 저장 공간(X-07). */
interface StorageRepository {
    /** 화면에 들어올 때 계산(폴더 크기 합산, 수백 ms). 지우기 후 다시 방출. */
    fun usage(): Flow<StorageUsage>

    /** 썸네일 캐시 비우기. 비운 바이트 수. */
    suspend fun clearThumbnailCache(): Long
}

/**
 * 권한 상태. **요청 자체는 UI**(Activity Result API)가 하고, 결과 후 [refresh] 를 부른다.
 * 앱이 다시 보일 때(ON_START)도 구현이 스스로 다시 확인한다.
 */
interface PermissionState {
    fun media(): Flow<AccessLevel>

    /** "미디어 관리" 특별 권한(삭제 확인 대화상자 생략, 선택). */
    fun manageMediaGranted(): Flow<Boolean>

    fun notificationsGranted(): Flow<Boolean>

    /**
     * 사진 위치 읽기(`ACCESS_MEDIA_LOCATION`, 런타임 권한). 사진 권한과 같은 요청에 넣으면 따로 묻지 않고 함께 받는다.
     * false 면 장소 앨범·장소 제안·정보 패널 위치가 비어 있다.
     */
    fun mediaLocationGranted(): Flow<Boolean>

    suspend fun refresh()
}

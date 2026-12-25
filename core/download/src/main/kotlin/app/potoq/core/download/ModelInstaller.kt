package app.potoq.core.download

import kotlinx.coroutines.flow.StateFlow

/**
 * 모델 묶음 설치기(2.8). `:core:download` 가 밖에 내놓는 유일한 받기 API. 주소·소켓은 밖으로 나가지 않는다
 * (호스트 이름·판·해시는 표시용으로 [InstallRequirements.source] 에 나간다, 2B-17).
 * `:core:data` 가 이것을 도메인 `ModelRepository` 로 옮긴다.
 *
 * 스레드: 모든 함수 main-safe. [state] 는 받는 중 최대 초당 2번 바뀐다.
 */
interface ModelInstaller {
    val state: StateFlow<InstallState>

    /** 받기 전 보여줄 크기, 남은 공간, 받는 곳. */
    fun requirements(): InstallRequirements

    /**
     * 받기 예약. 사용자 버튼 직후(앱이 보일 때)에만 부른다: 사용자 시작 작업(UIDT)은 그때만 예약된다.
     * [allowMetered] false 면 비데이터 네트워크(Wi-Fi)가 될 때까지 기다린다.
     */
    suspend fun start(allowMetered: Boolean): StartResult

    /** 받기 취소. 받은 부분은 남아 다음 [start] 때 이어받는다. */
    suspend fun cancel()

    /** 설치본·받은 부분을 지우고 다시 받는다. */
    suspend fun redownload(allowMetered: Boolean): StartResult
}

enum class StartResult {
    /** 예약됨(또는 이미 받는 중·설치됨). */
    STARTED,
    STORAGE_FULL,
    /** manifest 에 파일이 없다(묶음 미정, M1 전). */
    NO_BUNDLE,
    /** 시스템이 작업 예약을 거부했다(UIDT·WorkManager 모두). */
    SYSTEM_REJECTED,
}

data class InstallRequirements(val downloadBytes: Long, val installedBytes: Long, val freeBytes: Long, val source: BundleSource)

enum class InstallFailure { NETWORK, STORAGE_FULL, CORRUPTED, HOST_NOT_ALLOWED, SERVER, SYSTEM_REJECTED, UNKNOWN }

/** 설치 상태. 순서: NotInstalled → Queued → Downloading → Verifying → Installed. 실패는 어느 단계에서나 [Failed]. */
sealed interface InstallState {
    /** [bytesDone] > 0 이면 받다 멈춘 부분이 있다(취소 등). */
    data class NotInstalled(val bytesDone: Long = 0, val totalBytes: Long = 0) : InstallState

    /** 예약됨, 아직 시작 전. [waitingForUnmetered] = Wi-Fi 를 기다림. */
    data class Queued(val waitingForUnmetered: Boolean, val bytesDone: Long, val totalBytes: Long) : InstallState

    data class Downloading(val bytesDone: Long, val totalBytes: Long, val etaMs: Long?, val onMetered: Boolean) : InstallState

    /** 해시 확인·압축 풀기. */
    data class Verifying(val filesDone: Int, val filesTotal: Int) : InstallState

    /** @property manifestSha256 설치 때 확인한 manifest 해시(installed.json). 받기·adb 주입 모두 남긴다. */
    data class Installed(val bundleId: String, val installedAt: Long, val source: String, val manifestSha256: String) : InstallState

    data class Failed(val reason: InstallFailure, val bytesDone: Long, val totalBytes: Long) : InstallState
}

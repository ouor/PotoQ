package app.potoq.core.download.run

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.InstallFailure
import app.potoq.core.download.InstallState
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.InstallOutcome
import app.potoq.core.download.engine.InstallProgress
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 실행기(UIDT 작업·WorkManager 예비)가 같이 쓰는 한 번의 받기 실행. 동시에 하나만 돈다.
 * 상태는 최대 초당 2번 갱신한다(도메인 계약). 남은 시간은 최근 속도의 지수 평균으로 낸다.
 */
@Singleton
internal class DownloadRunner @Inject constructor(
    private val installer: BundleInstaller,
    private val store: InstallStateStore,
    private val specs: BundleSpecSource,
    private val installedPublisher: InstalledBundlePublisher,
) {
    private val mutex = Mutex()

    /** 끝나면 최종 상태를 돌려준다. 취소되면 CancellationException(상태는 부른 쪽이 정한다). */
    suspend fun run(onMetered: Boolean, onState: (InstallState) -> Unit = {}): InstallState = mutex.withLock {
        val spec = specs.current()
        var lastEmit = 0L
        var lastBytes = -1L
        var lastAt = 0L
        var speed = 0.0 // bytes/ms
        fun publish(state: InstallState, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < EMIT_INTERVAL_MS && store.state.value::class == state::class) return
            lastEmit = now
            store.state.value = state
            onState(state)
        }
        val outcome = installer.install(spec) { progress ->
            when (progress) {
                is InstallProgress.Downloading -> {
                    val now = System.currentTimeMillis()
                    if (lastBytes >= 0 && now > lastAt) {
                        val sample = (progress.bytesDone - lastBytes).toDouble() / (now - lastAt)
                        speed = if (speed == 0.0) sample else speed * 0.8 + sample * 0.2
                    }
                    lastBytes = progress.bytesDone
                    lastAt = now
                    val eta = if (speed > 0) ((progress.totalBytes - progress.bytesDone) / speed).toLong() else null
                    publish(InstallState.Downloading(progress.bytesDone, progress.totalBytes, eta, onMetered))
                }
                is InstallProgress.Verifying -> publish(InstallState.Verifying(progress.filesDone, progress.filesTotal), force = true)
            }
        }
        val final = when (outcome) {
            is InstallOutcome.Installed -> {
                installedPublisher.publish()
                InstallState.Installed(outcome.marker.bundleId, outcome.marker.installedAt, outcome.marker.source, outcome.marker.manifestSha256)
            }
            // 연결 끊김이 재시도(2·4·8초)보다 길다: 실패로 끝내지 않고 망을 기다린다(ARCHITECTURE 12, r5).
            // 부른 쪽(UIDT·WorkManager)이 [isWaitingForNetwork] 를 보고 망 조건으로 다시 예약한다.
            is InstallOutcome.Failed if outcome.reason == InstallFailure.NETWORK -> {
                PotoqLog.i(TAG) { "network lost, waiting: ${outcome.detail}" }
                InstallState.Queued(waitingForUnmetered = !onMetered, installer.partialBytes(spec), spec.downloadBytes)
            }
            is InstallOutcome.Failed -> {
                PotoqLog.w(TAG) { "install failed: ${outcome.reason} ${outcome.detail}" }
                InstallState.Failed(outcome.reason, installer.partialBytes(spec), spec.downloadBytes)
            }
        }
        publish(final, force = true)
        final
    }

    companion object {
        /** [run] 의 결과가 "망을 기다리며 다시 예약" 인지. */
        fun isWaitingForNetwork(final: InstallState) = final is InstallState.Queued

        private const val TAG = "Download"
        private const val EMIT_INTERVAL_MS = 500L
    }
}

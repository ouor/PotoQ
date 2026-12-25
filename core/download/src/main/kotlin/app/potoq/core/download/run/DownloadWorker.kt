package app.potoq.core.download.run

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.InstallFailure
import app.potoq.core.download.InstallState
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * 예비 실행기: UIDT 예약이 거부된 기기에서 WorkManager + FGS(dataSync)로 같은 [DownloadRunner] 를 돌린다.
 * Hilt 작업자 팩토리 없이(앱 설정을 건드리지 않게) 진입점으로 의존성을 얻는다.
 */
internal class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun runner(): DownloadRunner
        fun store(): InstallStateStore
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val notifications = DownloadNotifications(applicationContext)
        fun info(state: InstallState) = ForegroundInfo(
            DownloadNotifications.NOTIFICATION_ID,
            notifications.build(state),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        val store = deps.store()
        // 백그라운드에서 FGS 를 못 띄우면(Android 12+ 제한) Queued 에 멈추지 않게 SYSTEM_REJECTED 로 끝낸다.
        // 화면의 다시 시도는 앱이 보일 때라 UIDT 로 다시 예약된다.
        val fgs = runCatching { setForeground(info(store.state.value)) }
        if (fgs.isFailure) {
            PotoqLog.w(TAG, fgs.exceptionOrNull()) { "foreground start refused" }
            val s = store.state.value
            store.state.value = InstallState.Failed(InstallFailure.SYSTEM_REJECTED, s.bytesSoFar(), s.totalSoFar())
            return Result.failure()
        }
        val metered = inputData.getBoolean(DownloadScheduler.KEY_METERED, false)
        val final = deps.runner().run(onMetered = metered) { setForegroundAsync(info(it)) }
        return when {
            final is InstallState.Installed -> Result.success()
            DownloadRunner.isWaitingForNetwork(final) -> Result.retry() // 망 조건(CONNECTED/UNMETERED)이 다시 맞으면
            else -> Result.failure()
        }
    }

    private fun InstallState.bytesSoFar(): Long = when (this) {
        is InstallState.Queued -> bytesDone
        is InstallState.NotInstalled -> bytesDone
        is InstallState.Failed -> bytesDone
        else -> 0L
    }

    private fun InstallState.totalSoFar(): Long = when (this) {
        is InstallState.Queued -> totalBytes
        is InstallState.NotInstalled -> totalBytes
        is InstallState.Failed -> totalBytes
        else -> 0L
    }

    private companion object {
        const val TAG = "Download"
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        DownloadNotifications.NOTIFICATION_ID,
        DownloadNotifications(applicationContext).build(InstallState.Queued(false, 0, 0)),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )
}

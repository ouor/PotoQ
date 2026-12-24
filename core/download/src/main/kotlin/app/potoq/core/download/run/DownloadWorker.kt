package app.potoq.core.download.run

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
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
        setForeground(info(deps.store().state.value))
        val metered = inputData.getBoolean(DownloadScheduler.KEY_METERED, false)
        val final = deps.runner().run(onMetered = metered) { setForegroundAsync(info(it)) }
        return if (final is InstallState.Installed) Result.success() else Result.failure()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        DownloadNotifications.NOTIFICATION_ID,
        DownloadNotifications(applicationContext).build(InstallState.Queued(false, 0, 0)),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )
}

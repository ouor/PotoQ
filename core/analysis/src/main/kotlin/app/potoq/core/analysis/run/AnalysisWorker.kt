package app.potoq.core.analysis.run

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.potoq.core.analysis.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * 백그라운드 분석 작업(2.7). `(Context, WorkerParameters)` 생성자 + Hilt EntryPoint(r4 11.3, hilt-work 없음).
 * 전경 서비스 종류: Android 15+ mediaProcessing, 14 dataSync.
 */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun controller(): AnalysisController
    }

    override suspend fun doWork(): Result {
        val controller = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).controller()
        runCatching { setForeground(getForegroundInfo()) }
        return when (controller.runInWorker()) {
            AnalysisController.WorkerOutcome.DONE -> Result.success()
            AnalysisController.WorkerOutcome.RETRY_LATER -> Result.retry()
            AnalysisController.WorkerOutcome.NOT_RUNNABLE -> Result.success()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.analysis_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val notification = Notification.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(applicationContext.getString(R.string.analysis_title))
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return ForegroundInfo(NOTIFICATION_ID, notification, type)
    }

    private companion object {
        const val CHANNEL = "analysis"
        const val NOTIFICATION_ID = 0x5071
    }
}

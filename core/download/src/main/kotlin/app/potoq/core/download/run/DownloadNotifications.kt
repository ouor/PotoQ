package app.potoq.core.download.run

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import app.potoq.core.download.InstallState
import app.potoq.core.download.R

/** 받기 진행 알림(UIDT 필수, WorkManager 예비 경로의 FGS 알림도 같은 모양). 문구는 짧게: 제목 + 막대. */
internal class DownloadNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.download_channel), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun build(state: InstallState): Notification {
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
        when (state) {
            is InstallState.Downloading -> builder
                .setContentTitle(context.getString(R.string.download_title))
                .setProgress(PROGRESS_MAX, percent(state.bytesDone, state.totalBytes), state.totalBytes == 0L)
            is InstallState.Verifying -> builder
                .setContentTitle(context.getString(R.string.download_verifying))
                .setProgress(state.filesTotal, state.filesDone, false)
            else -> builder
                .setContentTitle(context.getString(R.string.download_title))
                .setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun openApp(): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

    companion object {
        const val CHANNEL = "model_download"
        const val NOTIFICATION_ID = 0x5070
        private const val PROGRESS_MAX = 100

        fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else ((done * PROGRESS_MAX) / total).toInt().coerceIn(0, PROGRESS_MAX)
    }
}

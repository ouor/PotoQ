package app.potoq.core.download.run

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.potoq.core.common.log.PotoqLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 받기 작업 예약(ARCHITECTURE 2.8 실행).
 * 1순위: 사용자 시작 데이터 전송 작업(UIDT, `setUserInitiated`). 앱이 보일 때(사용자 버튼 직후)만 예약된다.
 * 예비: UIDT 예약이 거부되면 WorkManager + FGS(dataSync) 로 같은 [DownloadRunner] 를 돌린다.
 * Wi-Fi 대기는 네트워크 조건(UNMETERED)으로 맡긴다. 주기 폴링 없음.
 */
@Singleton
internal class DownloadScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val jobs get() = context.getSystemService(JobScheduler::class.java)

    enum class Path { USER_INITIATED_JOB, WORK_MANAGER, REJECTED }

    fun schedule(allowMetered: Boolean, estimatedBytes: Long): Path {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (allowMetered) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED)
            .setEstimatedNetworkBytes(estimatedBytes, 0)
            .setExtras(PersistableBundle().apply { putBoolean(KEY_METERED, allowMetered) })
            .build()
        val uidt = runCatching { jobs.schedule(job) == JobScheduler.RESULT_SUCCESS }
            .onFailure { PotoqLog.w(TAG, it) { "UIDT schedule refused" } }
            .getOrDefault(false)
        if (uidt) return Path.USER_INITIATED_JOB
        return runCatching {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED)
                        .build(),
                )
                .setInputData(workDataOf(KEY_METERED to allowMetered))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            Path.WORK_MANAGER
        }.onFailure { PotoqLog.w(TAG, it) { "WorkManager enqueue failed" } }.getOrDefault(Path.REJECTED)
    }

    /** 예약된(또는 실행 중인) 작업이 있는지. 있으면 그 작업의 데이터 허용 여부. */
    fun pending(): Boolean? = jobs.getPendingJob(JOB_ID)?.extras?.getBoolean(KEY_METERED)

    fun cancel() {
        jobs.cancel(JOB_ID)
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val JOB_ID = 0x5070_0D01
        const val WORK_NAME = "model_download"
        const val KEY_METERED = "allow_metered"
        private const val TAG = "Download"
    }
}

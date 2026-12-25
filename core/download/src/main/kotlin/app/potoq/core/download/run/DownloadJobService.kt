package app.potoq.core.download.run

import android.app.job.JobParameters
import android.app.job.JobService
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.InstallState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 사용자 시작 데이터 전송 작업(UIDT) 실행기. 시작하자마자 진행 알림을 붙여야 한다(`setNotification`).
 * 시스템이 멈추면(네트워크 조건 해제 등) 다시 예약되고, 다음 실행에서 이어받는다.
 */
@AndroidEntryPoint
class DownloadJobService : JobService() {
    @Inject internal lateinit var runner: DownloadRunner

    @Inject internal lateinit var store: InstallStateStore

    @Inject internal lateinit var progress: DownloadProgressFacts

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val metered = params.extras.getBoolean(DownloadScheduler.KEY_METERED, false)
        val notifications = DownloadNotifications(this)
        fun post(state: InstallState) = setNotification(
            params,
            DownloadNotifications.NOTIFICATION_ID,
            notifications.build(state),
            JOB_END_NOTIFICATION_POLICY_REMOVE,
        )
        post(store.state.value)
        job = scope.launch {
            try {
                val final = runner.run(onMetered = metered) { post(it) }
                // 망 끊김: 시스템이 망 조건이 맞을 때 같은 작업을 다시 실행한다(UIDT 는 사용자 시작 상태 유지).
                jobFinished(params, DownloadRunner.isWaitingForNetwork(final))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PotoqLog.e(TAG, e) { "download job crashed" }
                store.state.value = InstallState.Failed(app.potoq.core.download.InstallFailure.UNKNOWN, progress.bytesDone(), progress.totalBytes())
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val reason = params.stopReason
        val byUser = reason == JobParameters.STOP_REASON_CANCELLED_BY_APP || reason == JobParameters.STOP_REASON_USER
        PotoqLog.i(TAG) { "job stopped reason=$reason" }
        job?.cancel()
        val metered = params.extras.getBoolean(DownloadScheduler.KEY_METERED, false)
        scope.launch {
            store.state.value = if (byUser) {
                InstallState.NotInstalled(progress.bytesDone(), progress.totalBytes())
            } else {
                InstallState.Queued(waitingForUnmetered = !metered, progress.bytesDone(), progress.totalBytes())
            }
        }
        return !byUser
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Download"
    }
}

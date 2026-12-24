package app.potoq.core.analysis.run

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.potoq.core.model.AnalysisPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 백그라운드 분석 예약(2.7): 고유 작업 `analysis`.
 * - WHEN_CHARGING: 충전 중 + 저장 공간 여유, KEEP(이미 예약·실행 중이면 그대로).
 * - ALL_NOW: 충전 조건 없이 배터리 여유만, REPLACE(조건 바꿔 바로).
 * - PAUSED: 취소.
 */
@Singleton
class AnalysisScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val work get() = WorkManager.getInstance(context)

    fun schedule(policy: AnalysisPolicy) {
        when (policy) {
            AnalysisPolicy.PAUSED -> work.cancelUniqueWork(UNIQUE)
            AnalysisPolicy.WHEN_CHARGING -> enqueue(
                Constraints.Builder().setRequiresCharging(true).setRequiresStorageNotLow(true).build(),
                ExistingWorkPolicy.KEEP,
            )
            AnalysisPolicy.ALL_NOW -> enqueue(
                Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build(),
                ExistingWorkPolicy.REPLACE,
            )
        }
    }

    private fun enqueue(constraints: Constraints, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<AnalysisWorker>().setConstraints(constraints).build()
        work.enqueueUniqueWork(UNIQUE, policy, request)
    }

    companion object {
        const val UNIQUE = "analysis"
    }
}

package app.potoq.core.analysis.policy

import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.PauseReason

/**
 * 기기 상태 한 순간(ARCHITECTURE 2.7 발열·배터리). [thermalStatus] 는 `PowerManager.THERMAL_STATUS_*` 값,
 * [thermalHeadroom] 은 `getThermalHeadroom(10s)`(모르면 null), [batteryTempTenthsC] 는 0.1°C 단위.
 */
data class DeviceSnapshot(
    val thermalStatus: Int,
    val thermalHeadroom: Float?,
    val batteryPercent: Int,
    val batteryTempTenthsC: Int,
    val charging: Boolean,
    val appVisible: Boolean,
)

/** 지금 돌려도 되는지와 속도. [maxPerSecond] 는 초당 최대 장수(0 이면 멈춤). */
data class RunDecision(
    val pauseReason: PauseReason?,
    val maxPerSecond: Double,
    val profile: PerformanceProfile,
) {
    val canRun: Boolean get() = pauseReason == null
}

/** 실행 주체. 앱 안 실행기와 WorkManager 작업은 조건이 다르다(2.7). */
enum class Runner { IN_APP, WORKER }

/**
 * 실행 정책(순수 함수, 시험 가능).
 * - 발열 `MODERATE`(2) 이상 → 일시정지. `LIGHT`(1) 또는 headroom ≥ 0.75 → 속도 절반.
 * - 배터리 온도 ≥ 40.0°C → 일시정지.
 * - 충전 중: 초당 [CHARGING_RATE]장, 성능 모드 CHARGING.
 * - 충전 아님: 앱 안 실행기가 앱이 보일 때만, 배터리 ≥ 30%, 초당 [VISIBLE_RATE]장(power_saver).
 *   WorkManager 작업은 정책 [AnalysisPolicy.ALL_NOW] 일 때만 충전 없이 돈다(배터리 30% 조건은 그대로).
 * - 정책 [AnalysisPolicy.PAUSED] → 사용자 일시정지.
 */
object RunPolicy {
    const val CHARGING_RATE = 15.0
    const val VISIBLE_RATE = 2.0
    const val ALL_NOW_ON_BATTERY_RATE = 8.0
    const val MIN_BATTERY_PERCENT = 30
    const val MAX_BATTERY_TEMP_TENTHS = 400
    const val THERMAL_LIGHT = 1
    const val THERMAL_MODERATE = 2
    const val HEADROOM_SLOW = 0.75f

    fun decide(device: DeviceSnapshot, policy: AnalysisPolicy, runner: Runner): RunDecision {
        fun pause(reason: PauseReason) = RunDecision(reason, 0.0, PerformanceProfile.BACKGROUND_SLOW)
        if (policy == AnalysisPolicy.PAUSED) return pause(PauseReason.USER)
        if (device.thermalStatus >= THERMAL_MODERATE) return pause(PauseReason.THERMAL)
        if (device.batteryTempTenthsC >= MAX_BATTERY_TEMP_TENTHS) return pause(PauseReason.BATTERY_HOT)

        val base = when {
            device.charging -> RunDecision(null, CHARGING_RATE, PerformanceProfile.CHARGING)
            device.batteryPercent < MIN_BATTERY_PERCENT -> return pause(PauseReason.BATTERY_LOW)
            policy == AnalysisPolicy.ALL_NOW -> RunDecision(null, ALL_NOW_ON_BATTERY_RATE, PerformanceProfile.BACKGROUND_SLOW)
            runner == Runner.IN_APP && device.appVisible -> RunDecision(null, VISIBLE_RATE, PerformanceProfile.BACKGROUND_SLOW)
            else -> return pause(PauseReason.WAITING_FOR_CHARGER)
        }
        val warm = device.thermalStatus == THERMAL_LIGHT || (device.thermalHeadroom ?: 0f) >= HEADROOM_SLOW
        return if (warm) base.copy(maxPerSecond = base.maxPerSecond / 2) else base
    }
}

package app.potoq.core.analysis.run

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import app.potoq.core.analysis.policy.DeviceSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 발열·배터리·앱 보임 상태(2.7). 발열 = `addThermalStatusListener`, 배터리 = `ACTION_BATTERY_CHANGED`(sticky),
 * 앱 보임 = 시작된 Activity 수(새 의존성 없이). headroom 은 실행기가 배치마다 [refreshHeadroom](초당 1회 이하 제약).
 */
@Singleton
class DeviceMonitor @Inject constructor(@ApplicationContext private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<DeviceSnapshot> = _state.asStateFlow()
    private var lastHeadroomAt = 0L

    init {
        power.addThermalStatusListener(context.mainExecutor) { status -> _state.update { it.copy(thermalStatus = status) } }
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = _state.update { it.withBattery(intent) }
            },
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        (context as? Application)?.registerActivityLifecycleCallbacks(VisibilityCallbacks())
    }

    fun refreshHeadroom() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHeadroomAt < 1_000) return
        lastHeadroomAt = now
        val h = power.getThermalHeadroom(HEADROOM_FORECAST_S).takeUnless { it.isNaN() }
        _state.update { it.copy(thermalHeadroom = h) }
    }

    private fun initial(): DeviceSnapshot {
        val base = DeviceSnapshot(
            thermalStatus = power.currentThermalStatus,
            thermalHeadroom = null,
            batteryPercent = 100,
            batteryTempTenthsC = 0,
            charging = false,
            appVisible = false,
        )
        return context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { base.withBattery(it) } ?: base
    }

    private fun DeviceSnapshot.withBattery(i: Intent): DeviceSnapshot {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return copy(
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else batteryPercent,
            batteryTempTenthsC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, batteryTempTenthsC),
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
        )
    }

    private inner class VisibilityCallbacks : Application.ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            started++
            _state.update { it.copy(appVisible = true) }
        }

        override fun onActivityStopped(activity: Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started == 0) _state.update { it.copy(appVisible = false) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val HEADROOM_FORECAST_S = 10
    }
}

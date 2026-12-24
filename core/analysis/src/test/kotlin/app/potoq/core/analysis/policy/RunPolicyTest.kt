package app.potoq.core.analysis.policy

import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.PauseReason
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RunPolicyTest {
    private val cool = DeviceSnapshot(0, 0.3f, 80, 300, charging = false, appVisible = true)

    @Test fun userPauseWins() {
        assertThat(RunPolicy.decide(cool.copy(charging = true), AnalysisPolicy.PAUSED, Runner.WORKER).pauseReason)
            .isEqualTo(PauseReason.USER)
    }

    @Test fun thermalModeratePauses() {
        assertThat(RunPolicy.decide(cool.copy(thermalStatus = 2, charging = true), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).pauseReason)
            .isEqualTo(PauseReason.THERMAL)
    }

    @Test fun hotBatteryPauses() {
        assertThat(RunPolicy.decide(cool.copy(batteryTempTenthsC = 400, charging = true), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).pauseReason)
            .isEqualTo(PauseReason.BATTERY_HOT)
    }

    @Test fun chargingFullSpeed() {
        val d = RunPolicy.decide(cool.copy(charging = true), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER)
        assertThat(d.maxPerSecond).isEqualTo(RunPolicy.CHARGING_RATE)
        assertThat(d.profile).isEqualTo(PerformanceProfile.CHARGING)
    }

    @Test fun warmHalvesSpeed() {
        assertThat(RunPolicy.decide(cool.copy(charging = true, thermalStatus = 1), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).maxPerSecond)
            .isEqualTo(RunPolicy.CHARGING_RATE / 2)
        assertThat(RunPolicy.decide(cool.copy(charging = true, thermalHeadroom = 0.8f), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).maxPerSecond)
            .isEqualTo(RunPolicy.CHARGING_RATE / 2)
    }

    @Test fun onBatteryOnlyVisibleInApp() {
        assertThat(RunPolicy.decide(cool, AnalysisPolicy.WHEN_CHARGING, Runner.IN_APP).maxPerSecond).isEqualTo(RunPolicy.VISIBLE_RATE)
        assertThat(RunPolicy.decide(cool.copy(appVisible = false), AnalysisPolicy.WHEN_CHARGING, Runner.IN_APP).pauseReason)
            .isEqualTo(PauseReason.WAITING_FOR_CHARGER)
        assertThat(RunPolicy.decide(cool, AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).pauseReason)
            .isEqualTo(PauseReason.WAITING_FOR_CHARGER)
    }

    @Test fun lowBatteryPausesUnlessCharging() {
        assertThat(RunPolicy.decide(cool.copy(batteryPercent = 29), AnalysisPolicy.ALL_NOW, Runner.WORKER).pauseReason)
            .isEqualTo(PauseReason.BATTERY_LOW)
        assertThat(RunPolicy.decide(cool.copy(batteryPercent = 29, charging = true), AnalysisPolicy.WHEN_CHARGING, Runner.WORKER).canRun).isTrue()
    }

    @Test fun rateLimiterSpacesItems() {
        var t = 0L
        val limiter = RateLimiter { t }
        assertThat(limiter.acquire(2.0)).isEqualTo(0)
        assertThat(limiter.acquire(2.0)).isEqualTo(500)
        t = 2_000
        assertThat(limiter.acquire(2.0)).isEqualTo(0)
    }

    @Test fun etaFromRecentSpeed() {
        val eta = EtaEstimator()
        assertThat(eta.etaMs(10)).isNull()
        eta.record(10, 1_000)
        assertThat(eta.etaMs(100)).isEqualTo(10_000)
    }
}

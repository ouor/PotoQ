package app.potoq.core.ui.status

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.potoq.core.designsystem.component.AnalysisChip
import app.potoq.core.designsystem.component.BannerTrailing
import app.potoq.core.designsystem.component.ProgressBanner
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AnalysisState
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.AnalysisStep
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.ModelFailReason
import app.potoq.core.model.ModelState
import app.potoq.core.model.PauseReason
import app.potoq.core.ui.R
import app.potoq.core.ui.format.PotoqFormat

/**
 * 진행 배너 한 개의 종류(SCREENS 2.3 우선순위: 오류 > 받기 > 분석 대기 > 분석 중 > 없음).
 * 도메인 상태 → 배너를 한 곳에서 정해 사진 탭·찾기·정리가 같은 모양을 쓴다.
 */
@Immutable
sealed interface StatusBannerKind {
    data class ModelMissing(val downloadBytes: Long?) : StatusBannerKind
    data class Downloading(val fraction: Float, val etaMs: Long?) : StatusBannerKind
    data class WaitingForWifi(val totalBytes: Long) : StatusBannerKind
    data class Preparing(val fraction: Float) : StatusBannerKind
    data class DownloadFailed(val done: Long, val total: Long) : StatusBannerKind
    /** 사용자가 받기를 멈춤(ModelState.Paused). 받은 만큼 진행 막대 + [이어 받기]. */
    data class DownloadPaused(val done: Long, val total: Long) : StatusBannerKind {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    data class StorageFull(val total: Long) : StatusBannerKind
    /** 분석 파일은 준비됐고 분석은 아직(충전 대기, 0%). */
    data object ReadyToAnalyze : StatusBannerKind
    /** [laterStep] = 의미 분석 뒤 단계(품질·글자·분류)면 그 단계와 수("글자 읽는 중 · 1,240 / 5,000"), 의미 분석이면 null. */
    data class Running(
        val fraction: Float,
        val etaMs: Long?,
        val charging: Boolean,
        val slowMode: Boolean,
        val laterStep: AnalysisStep? = null,
        val stepDone: Int = 0,
        val stepTotal: Int = 0,
    ) : StatusBannerKind
    data class PausedByUser(val fraction: Float) : StatusBannerKind
    data class Resting(val fraction: Float, val reason: PauseReason) : StatusBannerKind
    data class WaitingForCharger(val fraction: Float) : StatusBannerKind
    data object JustCompleted : StatusBannerKind

    val isWarning: Boolean get() = this is DownloadFailed || this is StorageFull

    companion object {
        /** null = 배너 없음. */
        fun from(model: ModelState, analysis: AnalysisStatus?, downloadBytes: Long? = null): StatusBannerKind? = when (model) {
            is ModelState.Failed -> if (model.reason == ModelFailReason.STORAGE_FULL) {
                StorageFull(model.totalBytes)
            } else {
                DownloadFailed(model.bytesDone, model.totalBytes)
            }
            is ModelState.Downloading -> Downloading(model.fraction, model.etaMs)
            is ModelState.WaitingForWifi -> WaitingForWifi(model.totalBytes)
            is ModelState.Verifying -> Preparing(0.9f + 0.05f * model.filesDone / model.filesTotal.coerceAtLeast(1))
            is ModelState.Preparing -> Preparing(0.95f + 0.05f * model.stepsDone / model.stepsTotal.coerceAtLeast(1))
            ModelState.NotInstalled -> ModelMissing(downloadBytes)
            is ModelState.Paused -> DownloadPaused(model.bytesDone, model.totalBytes)
            is ModelState.Ready -> analysis?.let { fromAnalysis(it, model.slowMode) }
        }

        private fun fromAnalysis(a: AnalysisStatus, slowMode: Boolean): StatusBannerKind? = when (a.state) {
            AnalysisState.IDLE -> if (a.justCompleted) JustCompleted else null
            AnalysisState.RUNNING -> Running(
                a.stepFraction, a.etaMs, a.charging, slowMode || a.backend == ComputeBackend.CPU,
                laterStep = a.step.takeIf { a.isLaterStep }, stepDone = a.stepDone, stepTotal = a.total,
            )
            AnalysisState.PAUSED -> when (val reason = a.pauseReason) {
                PauseReason.USER -> PausedByUser(a.stepFraction)
                PauseReason.THERMAL, PauseReason.BATTERY_HOT, PauseReason.BATTERY_LOW -> Resting(a.stepFraction, reason)
                PauseReason.WAITING_FOR_CHARGER -> if (a.analyzed == 0) ReadyToAnalyze else WaitingForCharger(a.stepFraction)
                PauseReason.MODEL_NOT_READY, PauseReason.NO_PERMISSION, null -> null
            }
        }
    }
}

/** 배너 동작 묶음. 쓰지 않는 동작은 기본값(아무것도 안 함). */
@Immutable
data class StatusBannerActions(
    val onOpen: () -> Unit = {},
    val onDownload: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCheckStorage: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onAnalyzeNow: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)

/** [StatusBannerKind] 를 진행 배너(10.4 표)로 그린다. [prefix] 는 찾기 탭 "말로 찾기 · " 같은 앞말. */
@Composable
fun StatusBanner(kind: StatusBannerKind, actions: StatusBannerActions, modifier: Modifier = Modifier, prefix: String? = null) {
    fun p(s: String) = if (prefix != null) "$prefix · $s" else s
    when (kind) {
        is StatusBannerKind.ModelMissing -> ProgressBanner(
            PotoqIcons.ModelDownload, p(stringResource(R.string.ui_model_file)), modifier,
            info = kind.downloadBytes?.let(PotoqFormat::bytes),
            trailing = BannerTrailing.Action(stringResource(R.string.ui_download), actions.onDownload),
        )
        is StatusBannerKind.Downloading -> ProgressBanner(
            PotoqIcons.ModelDownload, p(stringResource(R.string.ui_model_file_percent, PotoqFormat.percent(kind.fraction))), modifier,
            info = kind.etaMs?.let(PotoqFormat::eta), progress = kind.fraction, onClick = actions.onOpen,
        )
        is StatusBannerKind.WaitingForWifi -> ProgressBanner(
            PotoqIcons.Wifi, p(stringResource(R.string.ui_wifi_wait)), modifier,
            info = PotoqFormat.bytes(kind.totalBytes),
            trailing = BannerTrailing.Action(stringResource(R.string.ui_download_now), actions.onDownload),
        )
        is StatusBannerKind.Preparing -> ProgressBanner(
            PotoqIcons.ModelDownload, p(stringResource(R.string.ui_model_preparing)), modifier,
            progress = kind.fraction, trailing = BannerTrailing.None,
        )
        is StatusBannerKind.DownloadFailed -> ProgressBanner(
            PotoqIcons.WifiOff, p(stringResource(R.string.ui_download_paused)), modifier,
            info = PotoqFormat.bytesProgress(kind.done, kind.total),
            trailing = BannerTrailing.Action(stringResource(R.string.ui_retry), actions.onRetry), warning = true,
        )
        is StatusBannerKind.DownloadPaused -> ProgressBanner(
            PotoqIcons.Paused, p(stringResource(R.string.ui_download_paused)), modifier,
            info = PotoqFormat.bytesProgress(kind.done, kind.total),
            progress = kind.fraction, progressActive = false,
            trailing = BannerTrailing.Action(stringResource(R.string.ui_resume_download), actions.onDownload),
        )
        is StatusBannerKind.StorageFull -> ProgressBanner(
            PotoqIcons.StorageFull, p(stringResource(R.string.ui_storage_full)), modifier,
            info = stringResource(R.string.ui_bytes_needed, PotoqFormat.bytes(kind.total * 2)),
            trailing = BannerTrailing.Action(stringResource(R.string.ui_check_storage), actions.onCheckStorage), warning = true,
        )
        StatusBannerKind.ReadyToAnalyze -> ProgressBanner(
            PotoqIcons.Done, p(stringResource(R.string.ui_analysis_ready)), modifier,
            trailing = BannerTrailing.Close(actions.onDismiss), onClick = actions.onOpen,
        )
        is StatusBannerKind.Running -> {
            val pct = PotoqFormat.percent(kind.fraction)
            val (icon, info) = when {
                kind.slowMode -> PotoqIcons.SlowMode to stringResource(R.string.ui_slow_mode)
                kind.charging -> PotoqIcons.Charging to kind.etaMs?.let(PotoqFormat::eta)
                else -> PotoqIcons.Slow to stringResource(R.string.ui_slow)
            }
            val title = kind.laterStep?.let { step ->
                stringResource(R.string.ui_analysis_step_count, stepLabel(step), PotoqFormat.number(kind.stepDone), PotoqFormat.number(kind.stepTotal))
            } ?: stringResource(R.string.ui_analysis_percent, pct)
            ProgressBanner(icon, p(title), modifier, info = info, progress = kind.fraction, onClick = actions.onOpen)
        }
        is StatusBannerKind.PausedByUser -> ProgressBanner(
            PotoqIcons.Paused, p(stringResource(R.string.ui_analysis_paused_percent, PotoqFormat.percent(kind.fraction))), modifier,
            trailing = BannerTrailing.Action(stringResource(R.string.ui_resume), actions.onResume),
            progress = kind.fraction, progressActive = false,
        )
        is StatusBannerKind.Resting -> ProgressBanner(
            PotoqIcons.Thermal, p(stringResource(R.string.ui_analysis_resting_percent, PotoqFormat.percent(kind.fraction))), modifier,
            info = stringResource(if (kind.reason == PauseReason.BATTERY_LOW) R.string.ui_battery else R.string.ui_thermal),
            progress = kind.fraction, progressActive = false, onClick = actions.onOpen,
        )
        is StatusBannerKind.WaitingForCharger -> ProgressBanner(
            PotoqIcons.Charging, p(stringResource(R.string.ui_analysis_percent, PotoqFormat.percent(kind.fraction))), modifier,
            trailing = BannerTrailing.Action(stringResource(R.string.ui_analyze_now), actions.onAnalyzeNow),
            progress = kind.fraction, progressActive = false,
        )
        StatusBannerKind.JustCompleted -> ProgressBanner(
            PotoqIcons.Done, p(stringResource(R.string.ui_analysis_done)), modifier,
            trailing = BannerTrailing.Close(actions.onDismiss),
        )
    }
}

/** 의미 분석 뒤 단계 이름(배너·설정). 의미 분석(EMBED)은 "분석 N%" 그대로. */
@Composable
fun stepLabel(step: AnalysisStep): String = when (step) {
    AnalysisStep.QUALITY -> stringResource(R.string.ui_step_quality)
    AnalysisStep.OCR -> stringResource(R.string.ui_step_ocr)
    AnalysisStep.CLASSIFY, AnalysisStep.GROUP -> stringResource(R.string.ui_step_classify)
    AnalysisStep.DECODE, AnalysisStep.EMBED -> ""
}

/** 분석이 덜 끝났을 때만 보이는 진행 칩(찾기·결과·정리 상단). 끝났으면(할 일이 없으면) 아무것도 그리지 않는다. */
@Composable
fun AnalysisProgressChip(status: AnalysisStatus?, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (status == null || status.total == 0 || status.analyzed >= status.total || status.state == AnalysisState.IDLE) return
    AnalysisChip(PotoqFormat.percent(status.fraction), onClick, modifier, compact)
}

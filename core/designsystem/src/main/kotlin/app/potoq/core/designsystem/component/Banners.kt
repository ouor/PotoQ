package app.potoq.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface
import app.potoq.core.designsystem.theme.PotoqMotion

/** 배너 뒤쪽 요소. */
@Immutable
sealed interface BannerTrailing {
    /** › (배너 전체를 누르면 이동). */
    data object Chevron : BannerTrailing
    data class Action(val label: String, val onClick: () -> Unit) : BannerTrailing
    data class Close(val onClick: () -> Unit) : BannerTrailing
    data object None : BannerTrailing
}

/**
 * 진행 배너(10.4): 한 줄 — 아이콘 / 라벨 / 숫자·한 단어 / 뒤 동작 / 바닥 진행선 3dp.
 * 상태 차이는 아이콘과 한 단어로. [warning] 이면 errorContainer.
 *
 * @param progress null 이면 진행선 없음. [progressActive] false 면 회색(멈춤·발열).
 */
@Composable
fun ProgressBanner(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    info: String? = null,
    trailing: BannerTrailing = BannerTrailing.Chevron,
    progress: Float? = null,
    progressActive: Boolean = true,
    warning: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val container = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer
    val content = if (warning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    val body: @Composable () -> Unit = {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (info != null) {
                    Text(
                        info,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (warning) content else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                when (trailing) {
                    BannerTrailing.Chevron -> Icon(PotoqIcons.Chevron, null, Modifier.padding(horizontal = 8.dp).size(20.dp))
                    is BannerTrailing.Action -> TextButton(onClick = trailing.onClick) {
                        Text(trailing.label, color = if (warning) content else MaterialTheme.colorScheme.primary)
                    }
                    is BannerTrailing.Close -> IconButton(onClick = trailing.onClick) {
                        Icon(PotoqIcons.Close, stringResource(R.string.ds_close))
                    }
                    BannerTrailing.None -> Spacer(Modifier.width(12.dp))
                }
            }
            if (progress != null) {
                val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(PotoqMotion.MEDIUM), label = "banner")
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = if (progressActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    trackColor = MaterialTheme.colorScheme.secondaryContainer,
                    strokeCap = StrokeCap.Butt,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = container, contentColor = content, modifier = modifier, content = body)
    } else {
        Surface(shape = MaterialTheme.shapes.medium, color = container, contentColor = content, modifier = modifier, content = body)
    }
}

/** 권한 카드(10.4): primaryContainer 한 줄 — 아이콘 + "24장만 표시 중" + [모든 사진 허용]. */
@Composable
fun PermissionCard(text: String, actionLabel: String, onAction: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector = PotoqIcons.Image) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Button(onClick = onAction, contentPadding = ButtonDefaults.ContentPadding) { Text(actionLabel) }
        }
    }
}

@PotoqPreviews
@Composable
private fun BannersPreview() = PreviewSurface {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProgressBanner(PotoqIcons.ModelDownload, "분석 파일 38%", info = "약 6분", progress = 0.38f, onClick = {})
        ProgressBanner(PotoqIcons.Wifi, "Wi-Fi 대기", info = "370MB", trailing = BannerTrailing.Action("지금 받기") {})
        ProgressBanner(PotoqIcons.WifiOff, "받기 멈춤", info = "140 / 370MB", trailing = BannerTrailing.Action("다시 시도") {}, warning = true)
        ProgressBanner(PotoqIcons.Done, "분석 준비 완료", trailing = BannerTrailing.Close {})
        ProgressBanner(PotoqIcons.Charging, "분석 62%", info = "약 25분", progress = 0.62f, onClick = {})
        ProgressBanner(PotoqIcons.Paused, "분석 멈춤 62%", trailing = BannerTrailing.Action("다시 시작") {}, progress = 0.62f, progressActive = false)
        PermissionCard("24장만 표시 중", "모든 사진 허용", {})
    }
}

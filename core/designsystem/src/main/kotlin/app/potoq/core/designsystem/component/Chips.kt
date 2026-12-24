package app.potoq.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/**
 * 조건 칩(10.3).
 * - 고르기: [selected] false + [dropdown] true → 뒤 ▾ (누르면 시트)
 * - 켜짐: [selected] true → secondaryContainer + 뒤 x([onClear])
 * - 준비 안 됨: [enabled] false(38%)
 */
@Composable
fun ConditionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dropdown: Boolean = false,
    enabled: Boolean = true,
    onClear: (() -> Unit)? = null,
) {
    FilterChip(
        selected = selected,
        onClick = if (selected && onClear != null) onClear else onClick,
        label = { Text(label, maxLines = 1) },
        modifier = modifier,
        enabled = enabled,
        leadingIcon = icon?.let { { Icon(it, null, Modifier.size(18.dp)) } },
        trailingIcon = when {
            selected && onClear != null -> ({ Icon(PotoqIcons.Close, stringResource(R.string.ds_clear), Modifier.size(18.dp)) })
            dropdown -> ({ Icon(PotoqIcons.Dropdown, null, Modifier.size(18.dp)) })
            else -> null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}

/** 검색어에서 인식한 기간 칩: primaryContainer + event 아이콘 + x (자동으로 켜졌음을 색으로 구분). */
@Composable
fun PeriodChip(label: String, onClear: () -> Unit, modifier: Modifier = Modifier) {
    InputChip(
        selected = true,
        onClick = onClear,
        label = { Text(label, maxLines = 1) },
        modifier = modifier,
        leadingIcon = { Icon(PotoqIcons.Period, null, Modifier.size(18.dp)) },
        trailingIcon = { Icon(PotoqIcons.Close, stringResource(R.string.ds_clear), Modifier.size(18.dp)) },
        colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
    )
}

/** 빠른 칩(찾기 홈): AssistChip + 앞 아이콘. */
@Composable
fun QuickChip(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        modifier = modifier,
        enabled = enabled,
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
    )
}

/**
 * 분석 진행 칩(10.3): 16dp 확정형 원 + "분석 62%"(좁으면 "62%"). 누르면 설정 › 사진 분석.
 * 분석이 끝나면 호출 쪽이 지운다.
 */
@Composable
fun AnalysisChip(percent: Int, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val a11y = stringResource(R.string.ds_analysis_chip_a11y, percent)
    AssistChip(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = a11y },
        label = {
            Text(
                if (compact) stringResource(R.string.ds_percent, percent) else stringResource(R.string.ds_analysis_percent, percent),
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        leadingIcon = {
            CircularProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.5.dp,
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
            )
        },
        shape = CircleShape,
        border = null,
        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** 사실 칩(10.6): 36dp 알약, primary 아이콘 + 2~3단어. 첫 실행·개인정보. */
@Composable
fun FactChip(text: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 작은 표지 색조. */
enum class TagTone { PRIMARY, KEEP, NEUTRAL }

/** 작은 표지(권장, 남김 2장, 보호됨, 보관됨, 저장한 검색). */
@Composable
fun PotoqTag(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, tone: TagTone = TagTone.NEUTRAL) {
    val (bg, fg) = when (tone) {
        TagTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        TagTone.KEEP -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        TagTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = MaterialTheme.shapes.small, color = bg, contentColor = fg, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@PotoqPreviews
@Composable
private fun ChipsPreview() = PreviewSurface {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConditionChip("종류", selected = false, onClick = {}, dropdown = true)
            ConditionChip("영수증·서류", selected = true, onClick = {}, onClear = {})
            PeriodChip("지난달", onClear = {})
            QuickChip("동영상", PotoqIcons.Video, {})
            ConditionChip("영수증·서류", selected = false, onClick = {}, icon = PotoqIcons.Receipt, enabled = false)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnalysisChip(62, {})
            AnalysisChip(62, {}, compact = true)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FactChip("업로드 없음", PotoqIcons.NoUpload)
            FactChip("로그인 없음", PotoqIcons.NoLogin)
            FactChip("광고 없음", PotoqIcons.NoAds)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PotoqTag("권장", tone = TagTone.PRIMARY)
            PotoqTag("남김 2장", icon = PotoqIcons.Check, tone = TagTone.KEEP)
            PotoqTag("보호됨", icon = PotoqIcons.Protect)
            PotoqTag("보관됨", icon = PotoqIcons.Archive)
        }
    }
}


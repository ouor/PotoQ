package app.potoq.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/**
 * 분할 버튼(10.1). [compact] = 사진 탭 상단(높이 32), 아니면 40·가로 꽉 참(고르기 모드).
 * 컴팩트형은 글꼴 1.3배 이상에서 "전체 ▾" 드롭다운으로 바뀐다(3.4-3).
 */
@Composable
fun SegmentedToggle(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact && fontScaleNow >= 1.3f) {
        var open by remember { mutableStateOf(false) }
        Box(modifier) {
            TextButton(onClick = { open = true }) {
                Text(options[selectedIndex])
                Icon(PotoqIcons.Dropdown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEachIndexed { i, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        leadingIcon = if (i == selectedIndex) ({ Icon(PotoqIcons.Check, null) }) else null,
                        onClick = {
                            open = false
                            onSelect(i)
                        },
                    )
                }
            }
        }
        return
    }
    SingleChoiceSegmentedButtonRow(
        modifier = if (compact) modifier.height(36.dp) else modifier.fillMaxWidth().heightIn(min = 40.dp),
    ) {
        options.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selectedIndex,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) },
            )
        }
    }
}

@PotoqPreviews
@Composable
private fun SegmentedTogglePreview() = PreviewSurface {
    Column(Modifier.padding(16.dp)) {
        SegmentedToggle(listOf("전체", "찍은 사진"), 0, {}, compact = true)
        SegmentedToggle(listOf("모아 보기", "한 장씩", "비교"), 1, {})
    }
}

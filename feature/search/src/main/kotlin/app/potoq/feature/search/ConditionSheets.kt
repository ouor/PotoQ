package app.potoq.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.model.DateRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 조건 시트 한 줄: 라디오(하나 고르기) 또는 체크(여러 개). 줄 전체가 눌린다. */
@Composable
internal fun OptionRow(label: String, checked: Boolean, multi: Boolean, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(label) },
        leadingContent = {
            if (multi) Checkbox(checked = checked, onCheckedChange = null) else RadioButton(selected = checked, onClick = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** 조건 고르기 시트(10.3 ConditionChip ▾ → ModalBottomSheet 목록). 하나 고르기는 고르면 닫힌다. */
@Composable
internal fun <T> ConditionSheet(
    title: String,
    options: List<T>,
    label: @Composable (T) -> String,
    isChecked: (T) -> Boolean,
    multi: Boolean,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmSheet(title = title, onDismissRequest = onDismiss, actions = {}, body = {
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            items(options) { option ->
                OptionRow(label(option), isChecked(option), multi) {
                    onPick(option)
                    if (!multi) onDismiss()
                }
            }
        }
    })
}

/** 기간 직접 선택(M3 DateRangePicker). 선택 날짜는 UTC 자정 → 로컬 날짜 경계로 바꾼다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PeriodRangeDialog(onPick: (DateRange) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDateRangePickerState()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val zone = ZoneId.systemDefault()
                    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    val start = day(state.selectedStartDateMillis!!)
                    val end = day(state.selectedEndDateMillis ?: state.selectedStartDateMillis!!)
                    onPick(
                        DateRange(
                            start.atStartOfDay(zone).toInstant().toEpochMilli(),
                            end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.heightIn(max = 520.dp), title = null, headline = null, showModeToggle = false)
    }
}

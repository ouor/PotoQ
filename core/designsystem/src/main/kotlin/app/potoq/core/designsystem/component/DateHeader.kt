package app.potoq.core.designsystem.component

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/** 날짜 머리글 오른쪽 "그날 전체 선택" 원의 상태. */
enum class DaySelectState { NONE, PARTIAL, ALL }

/**
 * 날짜 머리글(10.2). "오늘 12월 25일 금요일" — [lead](titleSmall) + [rest](bodySmall 보조색).
 * [selectState] 가 있으면 오른쪽 48dp 원(그날 전체 선택). 머리글은 TalkBack 제목(heading).
 */
@Composable
fun DateHeader(
    lead: String,
    modifier: Modifier = Modifier,
    rest: String? = null,
    selectState: DaySelectState? = null,
    onToggleDay: () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.Bottom) {
            Text(lead, style = MaterialTheme.typography.titleSmall)
            if (rest != null) {
                Spacer(Modifier.width(6.dp))
                Text(rest, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (selectState != null) {
            val label = stringResource(if (selectState == DaySelectState.ALL) R.string.ds_unselect_day else R.string.ds_select_day)
            IconButton(onClick = onToggleDay, modifier = Modifier.semantics { contentDescription = label }) {
                if (selectState == DaySelectState.ALL) {
                    SelectionCircle(true, size = 24.dp)
                } else {
                    Box(Modifier.size(24.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
                }
            }
        } else {
            Spacer(Modifier.heightIn(min = 48.dp))
        }
    }
}

/** 월별 단계 머리글 "2023년 9월". */
@Composable
fun MonthHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@PotoqPreviews
@Composable
private fun DateHeaderPreview() = PreviewSurface {
    Column {
        DateHeader("오늘", rest = "12월 25일 금요일")
        DateHeader("어제", rest = "12월 24일 목요일", selectState = DaySelectState.ALL)
        DateHeader("12월 22일 화요일", selectState = DaySelectState.NONE)
        DateHeader("11월 25일 수요일", rest = "4장")
        MonthHeader("2023년 9월")
    }
}

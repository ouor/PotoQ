package app.potoq.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/**
 * 검색창(10.3): 알약 모양, 앞 돋보기, 뒤 마이크(입력 중이면 지우기). 찾기 홈 56dp / 결과·앨범 안 48dp.
 * 입력 상태는 호출 쪽이 가진다.
 */
@Composable
fun PotoqSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    enabled: Boolean = true,
    onSearch: (String) -> Unit = {},
    onMic: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth().height(height)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            Icon(PotoqIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            var focused by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    enabled = enabled,
                    singleLine = true,
                    // 입력 중이 아니면 긴 검색어를 가운데 줄여 보여 준다(3.5: 마지막 단어가 남게). 입력칸 글자는 그동안 감춘다.
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = if (focused || query.isEmpty()) LocalContentColor.current else Color.Transparent),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                    modifier = Modifier.fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .onFocusChanged { focused = it.isFocused },
                )
                if (!focused && query.isNotEmpty()) {
                    Text(query, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
            }
            when {
                query.isNotEmpty() -> IconButton(onClick = { onQueryChange("") }) {
                    Icon(PotoqIcons.Close, stringResource(R.string.ds_clear), Modifier.size(20.dp))
                }
                onMic != null -> IconButton(onClick = onMic, enabled = enabled) { Icon(PotoqIcons.Mic, stringResource(R.string.ds_mic)) }
            }
        }
    }
}

@PotoqPreviews
@Composable
private fun SearchFieldPreview() = PreviewSurface {
    Box(Modifier.padding(16.dp)) { PotoqSearchField("", {}, "이 앨범에서 찾기", onMic = {}) }
}

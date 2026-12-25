package app.potoq.core.ui.album

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AlbumSummary
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail

/**
 * "앨범에" 시트: 내 앨범 목록 + [새 앨범]. 사진 탭·뷰어·검색 결과가 같이 쓴다.
 * @param title 예: "3장 앨범에".
 */
@Composable
fun AlbumPickerSheet(
    title: String,
    albums: List<AlbumSummary>,
    onPick: (AlbumSummary) -> Unit,
    onCreate: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) {
        AlbumNameSheet(title = "새 앨범", initial = "", confirmLabel = "만들기", onConfirm = onCreate, onDismiss = onDismiss)
        return
    }
    ConfirmSheet(title = title, onDismissRequest = onDismiss, actions = {}, body = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item {
                ListItem(
                    modifier = Modifier.clickable { naming = true },
                    headlineContent = { Text("새 앨범") },
                    leadingContent = {
                        Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Icon(PotoqIcons.Add, null)
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            items(albums, key = { it.id.encode() }) { album ->
                ListItem(
                    modifier = Modifier.clickable { onPick(album) },
                    headlineContent = { Text(AlbumNames.of(album), maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                    supportingContent = { Text(PotoqFormat.photos(album.count)) },
                    leadingContent = {
                        Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium)) {
                            album.cover?.let { MediaThumbnail(it, Modifier.fillMaxSize()) }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    })
}

/** 이름 입력 시트(새 앨범·이름 바꾸기). 빈 이름이면 버튼 비활성. */
@Composable
fun AlbumNameSheet(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String? = null,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    ConfirmSheet(
        title = title,
        onDismissRequest = onDismiss,
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                singleLine = true,
                placeholder = placeholder?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(bottom = 8.dp),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        actions = { SheetPrimaryButton(confirmLabel, { onConfirm(name.trim()) }, enabled = name.isNotBlank()) },
    )
}


package app.potoq.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/** 섹션 제목(위 16, 아래 8, 최소 48) + 오른쪽 동작("모두 보기" 또는 [trailing]). */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
    inset: Boolean = true,
) {
    // inset=false: 이미 좌우 여백이 있는 목록 안(앨범 그리드 등)에서 칸과 왼쪽 끝을 맞춘다.
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (inset) 16.dp else 0.dp, end = if (inset) 8.dp else 0.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), modifier = Modifier.weight(1f).semantics { heading() })
        when {
            trailing != null -> trailing()
            actionLabel != null -> TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** 장소 섹션 [📍 제안 3] (10.5 SuggestionButton). */
@Composable
fun SuggestionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector = PotoqIcons.Place) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 40.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(text, modifier = Modifier.padding(start = 6.dp))
    }
}

/** 설정 묶음 제목(titleSmall primary). */
@Composable
fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** 설정 항목 뒤쪽. */
sealed interface SettingsTrailing {
    data object Chevron : SettingsTrailing
    data class Toggle(val checked: Boolean, val onCheckedChange: (Boolean) -> Unit) : SettingsTrailing
    data object None : SettingsTrailing
}

/**
 * 설정 항목(M3 ListItem). 부제목은 값만(설명 없음).
 * 스위치 항목은 줄 전체가 토글.
 */
@Composable
fun SettingsItem(
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    icon: ImageVector? = null,
    trailing: SettingsTrailing = SettingsTrailing.None,
    titleColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) {
    val rowModifier = when {
        trailing is SettingsTrailing.Toggle -> modifier.toggleable(trailing.checked, role = Role.Switch, onValueChange = trailing.onCheckedChange)
        onClick != null -> modifier.clickable(onClick = onClick)
        else -> modifier
    }
    ListItem(
        modifier = rowModifier.heightIn(min = 56.dp),
        headlineContent = { Text(title, color = titleColor) },
        supportingContent = if (value != null || below != null) {
            {
                Column {
                    if (value != null) Text(value)
                    below?.invoke()
                }
            }
        } else {
            null
        },
        leadingContent = icon?.let { { Icon(it, null) } },
        trailingContent = when (trailing) {
            SettingsTrailing.Chevron -> ({ Icon(PotoqIcons.Chevron, null) })
            is SettingsTrailing.Toggle -> ({ Switch(checked = trailing.checked, onCheckedChange = null) })
            SettingsTrailing.None -> null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** 앨범 커버 오른쪽 위 24dp 반투명 원 표지 종류. */
enum class AlbumMark { NONE, FAVORITE, VIDEO, RECENT, PROTECTED, PLACE, ARCHIVED, SAVED_SEARCH }

private fun AlbumMark.icon(): ImageVector? = when (this) {
    AlbumMark.NONE -> null
    AlbumMark.FAVORITE -> PotoqIcons.Favorite
    AlbumMark.VIDEO -> PotoqIcons.Play
    AlbumMark.RECENT -> PotoqIcons.Recent
    AlbumMark.PROTECTED -> PotoqIcons.Protect
    AlbumMark.PLACE -> PotoqIcons.Place
    AlbumMark.ARCHIVED -> PotoqIcons.Archive
    AlbumMark.SAVED_SEARCH -> PotoqIcons.SavedSearchFilled
}

/** 앨범 타일(10.5): 커버(모서리 12) + 이름 + 장수(숫자만). [width] 가 있으면 가로 줄용(112dp). */
@Composable
fun AlbumTile(
    name: String,
    count: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mark: AlbumMark = AlbumMark.NONE,
    width: Dp? = null,
    onLongClick: (() -> Unit)? = null,
    cover: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            // 누름 물결만 위 모서리를 둥글게: 아래까지 둥글게 자르면 장 수 첫 글자가 왼쪽 아래 모서리에 잘린다(B-m4).
            .clip(MaterialTheme.shapes.medium.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(PotoqTheme.colors.photoPlaceholder)) {
            cover()
            mark.icon()?.let {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(PotoqTheme.colors.photoBadge, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(it, null, tint = PotoqTheme.colors.onPhoto, modifier = Modifier.size(16.dp)) }
            }
        }
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(top = 8.dp))
        Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 큰 화면용 앨범 목록 항목(커버 56dp + 이름 + 장수). */
@Composable
fun AlbumListItem(
    name: String,
    count: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    cover: @Composable BoxScope.() -> Unit,
) {
    ListItem(
        modifier = modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
        supportingContent = { Text(count) },
        leadingContent = {
            Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(PotoqTheme.colors.photoPlaceholder), content = cover)
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@PotoqPreviews
@Composable
private fun ListsPreview() = PreviewSurface {
    Column {
        SectionHeader("장소", trailing = { SuggestionButton("제안 3", {}) })
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AlbumTile("즐겨찾기", "326", {}, Modifier.weight(1f), mark = AlbumMark.FAVORITE) { SyntheticPhoto(1) }
            AlbumTile("동영상", "2,104", {}, Modifier.weight(1f), mark = AlbumMark.VIDEO) { SyntheticPhoto(2) }
            AlbumTile("최근 추가", "58", {}, Modifier.weight(1f), mark = AlbumMark.RECENT) { SyntheticPhoto(3) }
        }
        SettingsGroupTitle("보기")
        SettingsItem("큰 화면", icon = PotoqIcons.LargeScreen, trailing = SettingsTrailing.Toggle(false) {})
        SettingsItem("개인정보", value = "연결 2건 · 보낸 데이터 0바이트", icon = PotoqIcons.Privacy, trailing = SettingsTrailing.Chevron, onClick = {})
        AlbumListItem("휴지통", "340장 · 1.2GB", {}) { SyntheticPhoto(4) }
    }
}

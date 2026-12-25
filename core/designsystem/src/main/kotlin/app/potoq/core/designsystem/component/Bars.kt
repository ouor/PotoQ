package app.potoq.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

// ---------------------------------------------------------------- 하단 탭 (10.1)

@Immutable
data class PotoqNavItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** 하단 탭 4개. 라벨 항상 표시, 라벨 글꼴 1.5배 상한. 정리 탭 배지 없음(O-10). */
@Composable
fun PotoqNavigationBar(
    items: List<PotoqNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier = modifier, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        ClampFontScale(1.5f) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(index) },
                    icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                    label = { Text(item.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 상단 막대 (10.1)

/**
 * 상단 막대. 탭 화면은 [onBack] 없이 제목만, 하위 화면은 뒤로 + 제목 + 부제목(2줄까지).
 * 높이는 최소 64dp, 큰 글씨에서 늘어난다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PotoqTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    navigationIcon: ImageVector = PotoqIcons.Back,
    navigationLabel: String = stringResource(R.string.ds_back),
    scrollBehavior: TopAppBarScrollBehavior? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    titleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        modifier = modifier,
        title = {
            if (titleContent != null) {
                titleContent()
            } else {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        // 제목은 이름(앨범·사람·검색어): 한 줄, 처음과 끝을 보인다(DESIGN_SYSTEM 3.5).
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis, // 여러 줄은 끝 줄임 허용(3.5 예외 1), 조용히 잘리지 않게
                        )
                    }
                }
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(navigationIcon, contentDescription = navigationLabel) }
            }
        },
        actions = actions,
        expandedHeight = 64.dp,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/** 아이콘만 있는 상단 막대 동작(48dp 터치, 이름 필수). */
@Composable
fun TopBarIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    IconButton(onClick = onClick, modifier = modifier, enabled = enabled) { Icon(icon, contentDescription = label) }
}

@Immutable
data class MenuAction(val label: String, val onClick: () -> Unit, val icon: ImageVector? = null, val enabled: Boolean = true, val danger: Boolean = false)

/** 더보기(⋮) + M3 DropdownMenu. */
@Composable
fun OverflowMenu(actions: List<MenuAction>, modifier: Modifier = Modifier, icon: ImageVector = PotoqIcons.More) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TopBarIcon(icon, stringResource(R.string.ds_more), onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            action.label,
                            color = if (action.danger) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    },
                    leadingIcon = action.icon?.let { { Icon(it, contentDescription = null) } },
                    enabled = action.enabled,
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** 선택 모드 상단: [닫기] "12장 선택" / 용량 + [모두 선택]. */
@Composable
fun SelectionTopBar(
    countText: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    sizeText: String? = null,
    onSelectAll: (() -> Unit)? = null,
    selectAllLabel: String = stringResource(R.string.ds_select_all),
) {
    PotoqTopBar(
        title = stringResource(R.string.ds_selected_count, countText),
        subtitle = sizeText,
        onBack = onClose,
        navigationIcon = PotoqIcons.Close,
        navigationLabel = stringResource(R.string.ds_close),
        modifier = modifier,
        actions = {
            if (onSelectAll != null) TextButton(onClick = onSelectAll) { Text(selectAllLabel) }
        },
    )
}

// ---------------------------------------------------------------- 선택 동작 막대 (10.1)

@Immutable
data class BarAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    /** 영구 삭제처럼 되돌릴 수 없는 동작만 error 색. 휴지통 삭제는 기본색. */
    val danger: Boolean = false,
)

/**
 * 선택 동작 막대. 보이는 버튼 최대 5개, 넘치면 마지막 칸이 "더보기"(메뉴).
 * 하단 탭 자리에 같은 높이로 바뀌어 들어온다. 라벨 글꼴 1.5배 상한.
 */
@Composable
fun SelectionActionBar(
    actions: List<BarAction>,
    modifier: Modifier = Modifier,
    overflow: List<MenuAction> = emptyList(),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    val visible = if (overflow.isEmpty() && actions.size <= 5) actions else actions.take(4)
    val hidden = if (visible.size < actions.size) {
        actions.drop(visible.size).map { MenuAction(it.label, it.onClick, it.icon, it.enabled, it.danger) } + overflow
    } else {
        overflow
    }
    Surface(color = containerColor, modifier = modifier) {
        ClampFontScale(1.5f) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .heightIn(min = PotoqTheme.dimens.actionBarHeight)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visible.forEach { ActionBarButton(it.label, it.icon, it.enabled, it.danger, it.onClick) }
                if (hidden.isNotEmpty()) {
                    var open by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        ActionBarButtonContent(stringResource(R.string.ds_more), PotoqIcons.MoreHoriz, true, false, { open = true }, Modifier.fillMaxWidth())
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            hidden.forEach { action ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            action.label,
                                            color = if (action.danger) MaterialTheme.colorScheme.error else Color.Unspecified,
                                        )
                                    },
                                    leadingIcon = action.icon?.let { { Icon(it, contentDescription = null) } },
                                    enabled = action.enabled,
                                    onClick = {
                                        open = false
                                        action.onClick()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.ActionBarButton(label: String, icon: ImageVector, enabled: Boolean, danger: Boolean, onClick: () -> Unit) {
    ActionBarButtonContent(label, icon, enabled, danger, onClick, Modifier.weight(1f))
}

@Composable
private fun ActionBarButtonContent(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    danger: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .heightIn(min = 64.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides color) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

// ---------------------------------------------------------------- 프리뷰

@PotoqPreviews
@Composable
private fun BarsPreview() = PreviewSurface {
    Column {
        PotoqTopBar(title = "사진", actions = { TopBarIcon(PotoqIcons.Search, "찾기", {}); OverflowMenu(emptyList()) })
        PotoqTopBar(title = "영수증·서류", subtitle = "자동 분류 · 보호됨 · 1,284장", onBack = {})
        SelectionTopBar(countText = "12장", sizeText = "34.2MB", onClose = {}, onSelectAll = {})
        SelectionActionBar(
            listOf(
                BarAction("공유", PotoqIcons.Share, {}),
                BarAction("바구니", PotoqIcons.Basket, {}),
                BarAction("앨범에", PotoqIcons.AddToAlbum, {}),
                BarAction("삭제", PotoqIcons.Delete, {}),
                BarAction("즐겨찾기", PotoqIcons.FavoriteBorder, {}),
                BarAction("비교", PotoqIcons.Compare, {}, enabled = false),
            ),
        )
        PotoqNavigationBar(
            items = listOf(
                PotoqNavItem("사진", PotoqIcons.TabPhotos, PotoqIcons.TabPhotosSelected),
                PotoqNavItem("찾기", PotoqIcons.TabSearch, PotoqIcons.TabSearchSelected),
                PotoqNavItem("앨범", PotoqIcons.TabAlbums, PotoqIcons.TabAlbumsSelected),
                PotoqNavItem("정리", PotoqIcons.TabCleanup, PotoqIcons.TabCleanupSelected),
            ),
            selectedIndex = 0,
            onSelect = {},
        )
    }
}

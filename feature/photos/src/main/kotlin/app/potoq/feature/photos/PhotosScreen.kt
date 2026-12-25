package app.potoq.feature.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.PermissionCard
import app.potoq.core.designsystem.component.QuickChip
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SegmentedToggle
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.SelectionTopBar
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.SheetTextButton
import app.potoq.core.designsystem.component.TopBarIcon
import app.potoq.core.designsystem.component.showUndo
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.R as UiR
import app.potoq.core.ui.album.AlbumPickerSheet
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.common.PlatformConfirmationEffect
import app.potoq.core.ui.common.rememberToday
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.grid.MediaGrid
import app.potoq.core.ui.permission.MediaLocationAccessEffect
import app.potoq.core.ui.permission.rememberMediaPermissionRequester
import app.potoq.core.ui.permission.storageSettingsIntent
import app.potoq.core.ui.rememberPlatformRequestLauncher
import app.potoq.core.ui.status.StatusBanner
import app.potoq.core.ui.status.StatusBannerActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** 사진 탭 밖으로 나가는 길. */
data class PhotosNav(
    val openViewer: (filter: MediaFilter, ref: MediaRef) -> Unit,
    val openSearch: () -> Unit,
    val openSettings: () -> Unit,
    val openAnalysisSettings: () -> Unit,
    val openTrash: () -> Unit,
    val openArchive: () -> Unit,
    val openSimilar: (List<MediaRef>) -> Unit,
    val openCompare: (List<MediaRef>) -> Unit,
    val openDayPick: (groupId: Long) -> Unit = {},
    /** 사진 탭을 다시 눌렀을 때(탭 신호) → 맨 위로. */
    val scrollToTop: Flow<Unit> = emptyFlow(),
)

/**
 * SC-01 사진 탭: 상단 막대(제목 · 전체/사진만 · 찾기 · 더보기) / 진행 배너 또는 권한 카드 /
 * 날짜 머리글 그리드 / (선택 모드) 선택 막대. 화면에 설명 문구 없음.
 */
@Composable
fun PhotosScreen(nav: PhotosNav, viewModel: PhotosViewModel = hiltViewModel()) {
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val photosOnly by viewModel.photosOnly.collectAsStateWithLifecycle()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val selectionBytes by viewModel.selectionBytes.collectAsStateWithLifecycle()
    val todayPick by viewModel.todayPick.collectAsStateWithLifecycle()
    val today by rememberToday()
    LaunchedEffect(today) { viewModel.setToday(today) }
    val warning by viewModel.warning.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val albums by viewModel.userAlbums.collectAsStateWithLifecycle()
    val rows = viewModel.timeline.collectAsLazyPagingItems()
    val gridState = rememberLazyGridState()
    val chrome = LocalAppChrome.current
    val context = LocalContext.current
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }

    val permission = rememberMediaPermissionRequester { viewModel.refreshPermission() }
    MediaLocationAccessEffect(hasPhotoAccess = access != null && access != AccessLevel.NONE) { viewModel.refreshPermission() }
    val launcher = rememberPlatformRequestLauncher { }
    PlatformConfirmationEffect(pending) { viewModel.onConfirmed(it) }
    HideAppBottomBar(selectionMode)
    BackHandler(enabled = selectionMode) { viewModel.clearSelection() }

    val trashedFmt = stringResource(R.string.trashed, "%s")
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(nav.scrollToTop) { nav.scrollToTop.collect { gridState.animateScrollToItem(0) } }
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is PhotosEvent.Trashed -> {
                    val undo = chrome.snackbar.showUndo(trashedFmt.format(PotoqFormat.photos(event.refs.size)), undoLabel)
                    if (undo) viewModel.undoTrash(event.refs)
                }
                is PhotosEvent.Message -> chrome.snackbar.showSnackbar(event.text)
                is PhotosEvent.Launch -> launcher.launch(event.request)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            SelectionTopBar(
                countText = PotoqFormat.photos(selection.count),
                sizeText = selectionBytes.takeIf { it > 0 }?.let(PotoqFormat::bytes),
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAll,
            )
        } else {
            PotoqTopBar(
                title = stringResource(R.string.photos_title),
                actions = {
                    // 볼 사진이 없으면(권한 없음·빈 라이브러리) 거르기·찾기는 숨긴다.
                    val hasPhotos = access != AccessLevel.NONE && layout?.isEmpty == false
                    if (hasPhotos) SegmentedToggle(
                        options = listOf(stringResource(R.string.photos_all), stringResource(R.string.photos_only)),
                        selectedIndex = if (photosOnly) 1 else 0,
                        onSelect = { viewModel.setPhotosOnly(it == 1) },
                        compact = true,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    if (hasPhotos) TopBarIcon(PotoqIcons.Search, stringResource(R.string.photos_search), nav.openSearch)
                    OverflowMenu(
                        buildList {
                            add(MenuAction(stringResource(R.string.photos_select), viewModel::startSelection))
                            if (access == AccessLevel.PARTIAL) add(MenuAction(stringResource(R.string.photos_pick_more), permission::request))
                            add(MenuAction(stringResource(R.string.photos_archive), nav.openArchive))
                            add(MenuAction(stringResource(R.string.photos_trash), nav.openTrash))
                            add(MenuAction(stringResource(R.string.photos_settings), nav.openSettings))
                        },
                    )
                },
            )
        }

        Box(Modifier.weight(1f)) {
            val currentLayout = layout
            when {
                access == AccessLevel.NONE -> EmptyState(
                    icon = PotoqIcons.NoPermission,
                    title = stringResource(UiR.string.ui_no_permission),
                    actionLabel = stringResource(if (permission.shouldOpenSettings) UiR.string.ui_open_settings else UiR.string.ui_allow_access),
                    onAction = permission::request,
                )
                currentLayout == null -> Unit // 첫 방출 전(300ms 이내): 빈 화면 그대로, 깜빡임 없음
                currentLayout.isEmpty -> EmptyState(PotoqIcons.NoPhotos, stringResource(UiR.string.ui_no_photos))
                else -> MediaGrid(
                    rows = rows,
                    layout = currentLayout,
                    step = step,
                    selection = selection,
                    selectionMode = selectionMode,
                    onOpen = { item: MediaItem, _ -> nav.openViewer(MediaFilter(photosOnly = photosOnly), item.ref) },
                    onSelectionChange = viewModel::setSelection,
                    onStepChange = viewModel::setStep,
                    onToggleDay = viewModel::toggleDay,
                    state = gridState,
                    topContent = if (selectionMode) null else topContent(
                        access = access,
                        count = currentLayout.mediaCount,
                        banner = banner,
                        todayPick = todayPick,
                        onTodayPick = nav.openDayPick,
                        onAllowAll = permission::request,
                        actions = StatusBannerActions(
                            onOpen = nav.openAnalysisSettings,
                            onDownload = { viewModel.startDownload() },
                            onRetry = { viewModel.startDownload() },
                            onCheckStorage = { context.startActivity(storageSettingsIntent()) },
                            onResume = viewModel::resumeAnalysis,
                            onAnalyzeNow = viewModel::analyzeNow,
                            onDismiss = { banner?.let(viewModel::dismissBanner) },
                        ),
                    ),
                )
            }
        }

        if (selectionMode) {
            val n = selection.count
            SelectionActionBar(
                actions = listOf(
                    BarAction(stringResource(R.string.action_share), PotoqIcons.Share, { viewModel.share() }, enabled = n > 0),
                    BarAction(stringResource(R.string.action_basket), PotoqIcons.Basket, viewModel::addToBasket, enabled = n > 0),
                    BarAction(stringResource(R.string.action_add_album), PotoqIcons.AddToAlbum, { pickingAlbum = true }, enabled = n > 0),
                    BarAction(stringResource(R.string.action_delete), PotoqIcons.Delete, viewModel::delete, enabled = n > 0),
                ),
                overflow = listOf(
                    MenuAction(stringResource(R.string.action_favorite), viewModel::favorite, PotoqIcons.FavoriteBorder, enabled = n > 0),
                    MenuAction(stringResource(R.string.action_similar), { nav.openSimilar(selection.refs.take(10)) }, PotoqIcons.Similar, enabled = n in 1..10),
                    MenuAction(stringResource(R.string.action_compare), { nav.openCompare(selection.refs.toList()) }, PotoqIcons.Compare, enabled = n in 2..4),
                    MenuAction(stringResource(R.string.action_share_no_location), { viewModel.share(stripLocation = true) }, PotoqIcons.LocationOff, enabled = n > 0),
                    MenuAction(stringResource(R.string.action_archive), viewModel::archive, PotoqIcons.Archive, enabled = n > 0),
                ),
            )
        }
    }

    warning?.let { plan ->
        val flagged = plan.warnings.flagged.size
        val rest = plan.refs.size - flagged
        ConfirmSheet(
            title = stringResource(R.string.warn_title, PotoqFormat.photos(flagged)),
            onDismissRequest = { viewModel.resolveWarning(null) },
        ) {
            if (rest > 0) {
                SheetPrimaryButton(
                    stringResource(R.string.warn_skip, PotoqFormat.photos(flagged), PotoqFormat.photos(rest)),
                    { viewModel.resolveWarning(TrashChoice.SKIP_FLAGGED) },
                )
            }
            SheetSecondaryButton(stringResource(R.string.warn_all, PotoqFormat.photos(plan.refs.size)), { viewModel.resolveWarning(TrashChoice.ALL) })
            SheetTextButton(stringResource(R.string.cancel), { viewModel.resolveWarning(null) })
        }
    }

    if (pickingAlbum) {
        AlbumPickerSheet(
            title = stringResource(R.string.albums_to, PotoqFormat.photos(selection.count)),
            albums = albums,
            onPick = { pickingAlbum = false; viewModel.addToAlbum(it) },
            onCreate = { pickingAlbum = false; viewModel.createAlbum(it) },
            onDismiss = { pickingAlbum = false },
        )
    }
}

private fun topContent(
    access: AccessLevel?,
    count: Int,
    banner: app.potoq.core.ui.status.StatusBannerKind?,
    todayPick: Pair<Long, Int>?,
    onTodayPick: (Long) -> Unit,
    onAllowAll: () -> Unit,
    actions: StatusBannerActions,
): (@Composable () -> Unit)? {
    if (access != AccessLevel.PARTIAL && banner == null && todayPick == null) return null
    return {
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (access == AccessLevel.PARTIAL) {
                PermissionCard(
                    text = stringResource(UiR.string.ui_partial_count, PotoqFormat.photos(count)),
                    actionLabel = stringResource(UiR.string.ui_allow_all),
                    onAction = onAllowAll,
                )
            } else if (banner != null) {
                StatusBanner(banner, actions)
            }
            todayPick?.let { (groupId, n) ->
                QuickChip(stringResource(R.string.photos_today_pick, PotoqFormat.photos(n)), PotoqIcons.Keep, { onTodayPick(groupId) })
            }
        }
    }
}


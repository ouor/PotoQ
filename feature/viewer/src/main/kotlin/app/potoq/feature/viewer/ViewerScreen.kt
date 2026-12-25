package app.potoq.feature.viewer

import android.content.ClipData
import kotlin.math.abs
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.PotoqViewerTheme
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.FactChip
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.TopBarIcon
import app.potoq.core.designsystem.component.showUndo
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.FeatureState
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.ViewerContext
import app.potoq.core.ui.album.AlbumPickerSheet
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.common.PlatformConfirmationEffect
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.rememberPlatformRequestLauncher
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/** 뷰어 밖으로 나가는 길. */
data class ViewerNav(
    val back: () -> Unit,
    val openSimilar: (MediaRef) -> Unit,
    val searchText: (String) -> Unit,
    val openAnalysis: () -> Unit,
)

/**
 * SC-02 뷰어: 검은 바탕, 좌우로 넘기기, 두 손가락·두 번 탭 확대(telephoto 서브샘플링), 한 번 탭으로 막대 숨김.
 * 위: 날짜·시각 / 글자 / 즐겨찾기 / 더보기. 아래: 공유 · 편집 · 비슷한 사진 · 삭제(휴지통 문맥은 되돌리기 · 영구 삭제).
 */
@Composable
fun ViewerScreen(contextArg: String, nav: ViewerNav, viewModel: ViewerViewModel = hiltViewModel()) {
    LaunchedEffect(contextArg) { viewModel.init(contextArg) }
    PotoqViewerTheme { ViewerContent(nav, viewModel) }
}

@Composable
private fun ViewerContent(nav: ViewerNav, viewModel: ViewerViewModel) {
    val pages = viewModel.pages.collectAsLazyPagingItems()
    val startIndex by viewModel.startIndex.collectAsStateWithLifecycle()
    val item by viewModel.item.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val features by viewModel.features.collectAsStateWithLifecycle()
    val textBlocks by viewModel.textBlocks.collectAsStateWithLifecycle()
    val motion by viewModel.motion.collectAsStateWithLifecycle()
    var playingMotion by remember { mutableStateOf<MediaRef?>(null) }
    val albums by viewModel.userAlbums.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chrome = LocalAppChrome.current
    val trashContext = viewModel.viewerContext is ViewerContext.Trash

    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showText by rememberSaveable { mutableStateOf(false) }
    var pickAlbum by rememberSaveable { mutableStateOf(false) }
    var confirmForever by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }

    val launcher = rememberPlatformRequestLauncher { }
    PlatformConfirmationEffect(pending) { viewModel.onConfirmed(it) }

    val trashedMsg = stringResource(R.string.v_trashed)
    val undoLabel = stringResource(R.string.v_undo)
    val restoredMsg = stringResource(R.string.v_restored)
    val basketMsg = stringResource(R.string.v_added_basket)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is ViewerEvent.Trashed -> launch {
                    if (chrome.snackbar.showUndo(trashedMsg, undoLabel)) viewModel.undoTrash(e.ref)
                }
                ViewerEvent.Restored -> launch { chrome.snackbar.showSnackbar(restoredMsg) }
                ViewerEvent.AddedToBasket -> launch { chrome.snackbar.showSnackbar(basketMsg) }
                is ViewerEvent.Message -> launch { chrome.snackbar.showSnackbar(e.text) }
                is ViewerEvent.Launch -> launcher.launch(e.request)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(PotoqTheme.colors.viewerBackground)
            // 확대 안 했을 때만: 위로 밀면 정보, 아래로 쓸면 닫기(SCREENS SC-02).
            .verticalSwipe(enabled = { !zoomed }, onUp = { showInfo = true }, onDown = nav.back),
    ) {
        val foreign = viewModel.viewerContext as? ViewerContext.Foreign
        val start = startIndex
        if (foreign != null) {
            ZoomablePhoto(Uri.parse(foreign.uri), placeholderKey = null, onTap = { chromeVisible = !chromeVisible })
        } else if (start != null && pages.itemCount > 0) {
            val pager = rememberPagerState(initialPage = start.coerceIn(0, pages.itemCount - 1)) { pages.itemCount }
            LaunchedEffect(pager, pages) {
                snapshotFlow { pager.settledPage }.collect { i ->
                    if (i < pages.itemCount) viewModel.onPage(pages.peek(i)?.ref)
                }
            }
            HorizontalPager(
                state = pager,
                key = pages.itemKey { "${it.ref.kind}:${it.ref.id}" },
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                val page = pages[index]
                when {
                    page == null -> Unit
                    page.kind == MediaKind.VIDEO -> VideoPage(
                        item = page,
                        current = pager.settledPage == index,
                        onTap = { chromeVisible = !chromeVisible },
                    )
                    else -> ZoomablePhoto(
                        MediaImages.contentUri(page.ref),
                        placeholderKey = MediaImages.thumbnailKey(page.ref),
                        onTap = { chromeVisible = !chromeVisible },
                        onZoomedChange = { if (pager.settledPage == index) zoomed = it },
                    )
                }
            }
        }

        val m = motion
        val motionRef = playingMotion
        if (m != null && motionRef != null && motionRef == item?.ref) {
            MotionOverlay(motionRef, m, onEnd = { playingMotion = null })
        }

        val current = item
        AnimatedVisibility(chromeVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            PotoqTopBar(
                title = current?.let { PotoqFormat.date(it.takenAt) } ?: "",
                subtitle = current?.let { PotoqFormat.time(it.takenAt) },
                onBack = nav.back,
                containerColor = PotoqTheme.colors.photoScrimTop,
                actions = {
                    if (current != null && !trashContext) {
                        if (motion != null) {
                            TopBarIcon(PotoqIcons.MotionPhoto, stringResource(R.string.v_play), { playingMotion = current.ref })
                        }
                        if (textBlocks?.lines?.isNotEmpty() == true) {
                            TopBarIcon(PotoqIcons.Text, stringResource(R.string.v_text), { showText = true })
                        }
                        TopBarIcon(
                            if (current.isFavorite) PotoqIcons.Favorite else PotoqIcons.FavoriteBorder,
                            stringResource(if (current.isFavorite) R.string.v_unfavorite else R.string.v_favorite),
                            viewModel::toggleFavorite,
                        )
                        OverflowMenu(
                            listOf(
                                MenuAction(stringResource(R.string.v_info), { showInfo = true }, PotoqIcons.Info),
                                MenuAction(stringResource(R.string.v_add_basket), { viewModel.addToBasket(current.ref) }, PotoqIcons.Basket),
                                MenuAction(stringResource(R.string.v_add_album), { pickAlbum = true }, PotoqIcons.AddToAlbum),
                                MenuAction(stringResource(R.string.v_share_no_location), { viewModel.share(current.ref, stripLocation = true) }, PotoqIcons.LocationOff),
                                MenuAction(stringResource(R.string.v_archive), { viewModel.setArchived(current.ref, true) }, PotoqIcons.Archive),
                                MenuAction(stringResource(R.string.v_open_with), { context.openWith(current) }, PotoqIcons.OpenWith),
                            ),
                        )
                    }
                },
            )
        }

        AnimatedVisibility(chromeVisible && current != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            val shown = current ?: return@AnimatedVisibility
            val ref = shown.ref
            val similarState = features?.similar
            SelectionActionBar(
                containerColor = PotoqTheme.colors.photoScrimBottom,
                modifier = Modifier.navigationBarsPadding(),
                actions = if (trashContext) {
                    listOf(
                        BarAction(stringResource(R.string.v_restore), PotoqIcons.Restore, { viewModel.restore(ref) }),
                        BarAction(stringResource(R.string.v_delete_forever), PotoqIcons.DeleteForever, { confirmForever = true }, danger = true),
                    )
                } else {
                    listOf(
                        BarAction(stringResource(R.string.v_share), PotoqIcons.Share, { viewModel.share(ref) }),
                        BarAction(stringResource(R.string.v_edit), PotoqIcons.Edit, { context.edit(shown) }, enabled = shown.kind == MediaKind.IMAGE),
                        BarAction(
                            stringResource(R.string.v_similar),
                            PotoqIcons.Similar,
                            { if (similarState == FeatureState.NEEDS_MODEL) nav.openAnalysis() else nav.openSimilar(ref) },
                        ),
                        BarAction(stringResource(R.string.v_delete), PotoqIcons.Delete, { viewModel.trash(ref) }),
                    )
                },
            )
        }
    }

    val current = item
    if (showInfo && current != null) {
        InfoSheet(current, viewModel, nav, onDismiss = { showInfo = false })
    }
    val blocks = textBlocks
    if (showText && blocks != null) {
        TextSheet(blocks, onSearch = { showText = false; nav.searchText(it) }, onDismiss = { showText = false })
    }
    if (pickAlbum && current != null) {
        AlbumPickerSheet(
            title = stringResource(R.string.v_to_album),
            albums = albums,
            onPick = { pickAlbum = false; viewModel.addToAlbum(current.ref, it) },
            onCreate = { pickAlbum = false; viewModel.createAlbum(current.ref, it) },
            onDismiss = { pickAlbum = false },
        )
    }
    if (confirmForever && current != null) {
        ConfirmDialog(
            title = stringResource(R.string.v_delete_forever_q),
            text = stringResource(R.string.v_cannot_undo),
            confirmLabel = stringResource(R.string.v_delete_forever),
            destructive = true,
            onConfirm = { confirmForever = false; viewModel.deleteForever(current.ref) },
            onDismiss = { confirmForever = false },
        )
    }
}

/** 원본 content:// 를 Coil 기본 경로로, telephoto 가 큰 사진을 타일로 나눠 그린다. 썸네일이 자리 그림. */
@Composable
private fun ZoomablePhoto(uri: Uri, placeholderKey: String?, onTap: () -> Unit, onZoomedChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val zoomState = rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 8f))
    val currentOnZoomedChange by rememberUpdatedState(onZoomedChange)
    LaunchedEffect(zoomState) {
        snapshotFlow { (zoomState.zoomFraction ?: 0f) > 0.01f }.collect { currentOnZoomedChange(it) }
    }
    val request = remember(uri, placeholderKey) {
        ImageRequest.Builder(context)
            .data(uri)
            .apply { placeholderKey?.let { placeholderMemoryCacheKey(MemoryCache.Key(it)) } }
            .build()
    }
    ZoomableAsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        state = rememberZoomableImageState(zoomState),
        onClick = { onTap() },
    )
}

/** 동영상: 이 페이지가 화면에 있을 때만 플레이어를 만든다. 처음엔 썸네일 + 재생 버튼. */
@Composable
private fun VideoPage(item: MediaItem, current: Boolean, onTap: () -> Unit) {
    val context = LocalContext.current
    var started by remember(item.ref) { mutableStateOf(false) }
    if (!current) started = false
    Box(Modifier.fillMaxSize().clickable(onClick = onTap), contentAlignment = Alignment.Center) {
        if (started) {
            val player = remember(item.ref) {
                localPlayer(context, MediaImages.contentUri(item.ref)).apply {
                    repeatMode = Player.REPEAT_MODE_OFF
                    prepare()
                    playWhenReady = true
                }
            }
            var playing by remember(player) { mutableStateOf(true) }
            DisposableEffect(player) {
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        playing = isPlaying
                    }
                }
                player.addListener(listener)
                onDispose {
                    player.removeListener(listener)
                    player.release()
                }
            }
            PlayerSurface(player = player, modifier = Modifier.fillMaxSize())
            PlayButton(playing) { if (player.isPlaying) player.pause() else player.play() }
        } else {
            MediaThumbnail(item.ref, sizePx = MediaImages.LARGE, modifier = Modifier.fillMaxSize())
            PlayButton(false) { started = true }
        }
    }
}

/** 움직이는 사진: 사진 위에서 동영상 구간을 한 번 재생하고 사라진다. 누르면 멈춤. */
@Composable
private fun MotionOverlay(ref: MediaRef, motion: MotionVideo, onEnd: () -> Unit) {
    val context = LocalContext.current
    val player = remember(ref, motion) {
        localPlayer(context, MediaImages.contentUri(ref), motion.offset to motion.length).apply {
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnd()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) = onEnd()
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    Box(Modifier.fillMaxSize().clickable(onClick = onEnd)) {
        PlayerSurface(player = player, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(72.dp).clip(CircleShape).background(PotoqTheme.colors.photoBadge),
    ) {
        Icon(
            if (playing) PotoqIcons.Pause else PotoqIcons.Play,
            stringResource(if (playing) R.string.v_pause else R.string.v_play),
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

/** 정보 패널: 날짜·시각, 해상도·용량, 폴더, 위치 유무, 메모, 비슷한 사진, 보낸 기록. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheet(item: MediaItem, viewModel: ViewerViewModel, nav: ViewerNav, onDismiss: () -> Unit) {
    val info by viewModel.info.collectAsStateWithLifecycle()
    val memo by viewModel.memo.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(PotoqFormat.dateTimeLong(item.takenAt), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "${PotoqFormat.resolution(item.width, item.height)} · ${PotoqFormat.bytes(item.sizeBytes)}" +
                    (item.durationMs?.let { " · ${PotoqFormat.duration(it)}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                info.details?.let { d ->
                    FactChip(stringResource(R.string.v_folder, d.folderName), PotoqIcons.Folder)
                    if (d.hasLocation) {
                        FactChip(stringResource(R.string.v_has_location), PotoqIcons.Place)
                    } else {
                        FactChip(stringResource(R.string.v_no_location), PotoqIcons.LocationOff)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            var text by remember(item.ref, memo) { mutableStateOf(memo.orEmpty()) }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.v_memo_hint)) },
                leadingIcon = { Icon(PotoqIcons.Memo, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { viewModel.saveMemo(item.ref, text) }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (info.similar.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                SectionHeader(
                    title = stringResource(R.string.v_similar),
                    actionLabel = stringResource(R.string.v_see_all),
                    onAction = { onDismiss(); nav.openSimilar(item.ref) },
                    inset = false,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(info.similar, key = { "${it.ref.kind}:${it.ref.id}" }) { s ->
                        Box(Modifier.size(80.dp).clip(MaterialTheme.shapes.small).background(PotoqTheme.colors.photoPlaceholder)) {
                            MediaThumbnail(s.ref, sizePx = MediaImages.SMALL)
                        }
                    }
                }
            }
            if (info.sent.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                SectionHeader(title = stringResource(R.string.v_sent_history), inset = false)
                info.sent.forEach { r ->
                    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PotoqIcons.Sent, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(12.dp))
                        Text(r.targetLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(PotoqFormat.date(r.sentAt), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { viewModel.deleteSentRecord(r.id) }) {
                            Icon(PotoqIcons.Close, stringResource(R.string.v_delete_record))
                        }
                    }
                }
            }
        }
    }
}

/** 사진 속 글자: 줄 목록(누르면 그 글자로 찾기), 모두 복사. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(blocks: OcrBlocks, onSearch: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.v_text_lines, blocks.lines.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { context.copy(blocks.fullText); scope.launch { state.hide(); onDismiss() } }) {
                    Text(stringResource(R.string.v_copy_all))
                }
            }
            blocks.lines.take(30).forEach { line ->
                Text(
                    line.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable { onSearch(line.text) }.padding(vertical = 10.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

private fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, text))
}

private fun Context.edit(item: MediaItem) {
    val intent = Intent(Intent.ACTION_EDIT).setDataAndType(MediaImages.contentUri(item.ref), item.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    runCatching { startActivity(Intent.createChooser(intent, null)) }
}

private fun Context.openWith(item: MediaItem) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(MediaImages.contentUri(item.ref), item.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(Intent.createChooser(intent, null)) }
}

/**
 * 세로로 크게 민 한 손가락 제스처만 본다(Initial 단계에서 엿보기만, 소비하지 않음 → 좌우 넘기기·확대는 그대로).
 */
private fun Modifier.verticalSwipe(enabled: () -> Boolean, onUp: () -> Unit, onDown: () -> Unit): Modifier =
    pointerInput(Unit) {
        val threshold = 72.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dx = 0f
            var dy = 0f
            var multi = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) multi = true
                event.changes.firstOrNull { it.id == down.id }?.let {
                    dx += it.position.x - it.previousPosition.x
                    dy += it.position.y - it.previousPosition.y
                }
            } while (event.changes.any { it.pressed })
            if (!multi && enabled() && abs(dy) > threshold && abs(dy) > 2 * abs(dx)) {
                if (dy < 0) onUp() else onDown()
            }
        }
    }

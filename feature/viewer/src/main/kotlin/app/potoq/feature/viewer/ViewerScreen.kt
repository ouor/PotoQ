package app.potoq.feature.viewer

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.LocalContainerTransform
import app.potoq.core.ui.motion.containerDestination
import androidx.compose.ui.text.style.TextOverflow
import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.Animatable
import kotlin.math.abs
import androidx.compose.runtime.rememberUpdatedState
import app.potoq.core.common.log.PotoqLog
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.compose.foundation.layout.aspectRatio
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.PotoqViewerTheme
import app.potoq.core.designsystem.component.PotoqFileNameText
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.FactChip
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.PotoqSheet
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.TopBarIcon
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.FeatureState
import app.potoq.core.model.MediaItem
import app.potoq.core.model.ModelState
import app.potoq.core.model.MediaKind
import app.potoq.core.model.ForeignImage
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.ViewerContext
import app.potoq.core.ui.album.AlbumPickerSheet
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.common.ViewerOpenTrace
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.rememberPlatformRequestLauncher
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.DynamicZoomSpec
import me.saket.telephoto.zoomable.DynamicZoomSpecInputs
import me.saket.telephoto.zoomable.DynamicZoomSpecScope
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import app.potoq.core.ui.format.isRaw
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.statusBarsPadding
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Offset
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.DoubleClickToZoomListener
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
fun ViewerScreen(contextArg: String, nav: ViewerNav, review: String? = null, viewModel: ViewerViewModel = hiltViewModel()) {
    LaunchedEffect(contextArg) { viewModel.init(contextArg, review) }
    // 누른 사진은 문맥에 이미 있다: 목록·시작 위치를 DB 에서 찾는 동안에도 그 사진부터 그린다.
    val tapped = remember(contextArg) { runCatching { ViewerContext.decode(contextArg).start }.getOrNull() }
    PotoqViewerTheme { ViewerContent(nav, viewModel, tapped) }
}

@Composable
private fun ViewerContent(nav: ViewerNav, viewModel: ViewerViewModel, tapped: MediaRef?) {
    // 추적 전용(벤치마크). 첫 컴포지션 = 전환 시작. 값은 쓰지 않는다(remember 는 Unit 을 돌려주면 안 된다).
    @Suppress("UNUSED_VARIABLE")
    val navTraced = remember {
        ViewerOpenTrace.endPhase(ViewerOpenTrace.NAV)
        ViewerOpenTrace.beginPhase(ViewerOpenTrace.DATA)
        true
    }
    val pages = viewModel.pages.collectAsLazyPagingItems()
    val startIndex by viewModel.startIndex.collectAsStateWithLifecycle()
    val item by viewModel.item.collectAsStateWithLifecycle()
    val reviewKeep by viewModel.reviewKeep.collectAsStateWithLifecycle()
    val shot by viewModel.shot.collectAsStateWithLifecycle()
    val features by viewModel.features.collectAsStateWithLifecycle()
    val modelState by viewModel.model.collectAsStateWithLifecycle()
    val textBlocks by viewModel.textBlocks.collectAsStateWithLifecycle()
    val motion by viewModel.motion.collectAsStateWithLifecycle()
    var playingMotion by remember { mutableStateOf<MediaRef?>(null) }
    val albums by viewModel.userAlbums.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chrome = LocalAppChrome.current
    val trashContext = viewModel.viewerContext is ViewerContext.Trash

    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    // 정보 패널이 열릴 때의 막대 상태. 닫히면 그대로 되돌린다(패널 위 제스처가 사진 탭으로 새도 영향 없음).
    var chromeBeforeInfo by rememberSaveable { mutableStateOf(true) }
    var showText by rememberSaveable { mutableStateOf(false) }
    var pickAlbum by rememberSaveable { mutableStateOf(false) }
    var confirmForever by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    // 페이저가 지금 보여 주는 사진과 넘기는 중인지(리뷰 6): 넘기는 동안이나 item(DB 왕복)이 아직 앞 사진이면
    // 지우기·표지 같은 동작을 받지 않는다(화면엔 새 사진인데 앞 사진에 걸리지 않게).
    var pagerRef by remember { mutableStateOf<MediaRef?>(null) }
    // 지금 페이지의 확대 비율(%). 표지는 페이저 밖 겹에서 그린다(B-M7).
    var zoomPercent by remember { mutableStateOf<Int?>(null) }
    // 페이저 순번(1부터)과 전체 장수. 고르기·검토 뷰어 머리글 "2/3"(2B-16).
    var position by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pagerMoving by remember { mutableStateOf(false) }
    // 넘겨서 멈춘 사진: 닫을 때 그 사진 칸으로 줄어든다(컨테이너 변형의 짝). 목록 준비 전에는 누른 사진.
    var settledRef by remember { mutableStateOf(tapped) }
    val containerTransform = LocalContainerTransform.current

    val launcher = rememberPlatformRequestLauncher { }
    // 시스템 확인·휴지통 되돌리기 스낵바·실패 문구.
    val manageMedia = rememberManageMediaPrompt()
    // 지운 사진. 목록이 그 사진을 곧 빼지 않으면(캐시된 목록 등) 다음 사진으로 넘긴다.
    var trashedRef by remember { mutableStateOf<MediaRef?>(null) }
    SelectionEffects(viewModel.actionsFlow, onDone = {}, onTrashed = { refs ->
        trashedRef = refs.firstOrNull()
        manageMedia.onTrashed()
    })

    val restoredMsg = stringResource(R.string.v_restored)
    val similarWaitFmt = stringResource(R.string.v_similar_wait, "%s")
    val basketMsg = stringResource(R.string.v_added_basket)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                ViewerEvent.Restored -> launch { chrome.snackbar.showSnackbar(restoredMsg) }
                ViewerEvent.AddedToBasket -> launch { chrome.snackbar.showSnackbar(basketMsg) }
                is ViewerEvent.Message -> launch { chrome.snackbar.showSnackbar(e.text) }
                is ViewerEvent.Launch -> launcher.launch(e.request)
            }
        }
    }

    val reveal = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val infoFirstRun = remember { booleanArrayOf(true) }
    LaunchedEffect(showInfo) {
        val first = infoFirstRun[0].also { infoFirstRun[0] = false }
        if (showInfo) { if (!first) chromeBeforeInfo = chromeVisible } else if (!first) chromeVisible = chromeBeforeInfo
        reveal.animateTo(if (showInfo) 1f else 0f)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // 사진 칸에서 열고 닫을 때 칸 ↔ 뷰어 컨테이너 변형(짝 칸이 화면에 없으면 페이드).
            .containerDestination(settledRef?.let(ContainerKey::Media), background = null)
            .background(PotoqTheme.colors.viewerBackground)
            // 확대 안 했을 때만: 위로 밀면 정보, 아래로 쓸면 닫기(SCREENS SC-02).
            .verticalSwipe(enabled = { !zoomed }, onUp = { showInfo = true }, onDown = { if (showInfo) showInfo = false else nav.back() }),
    ) {
        val panelHeightPx = with(LocalDensity.current) { (maxHeight * 0.62f).toPx() }
        val foreign = viewModel.viewerContext as? ViewerContext.Foreign
        val start = startIndex
        // 정보 패널이 열리는 만큼 사진을 위로 민다.
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -reveal.value * panelHeightPx * 0.5f }) {
        if (foreign != null) {
            // 다른 앱이 연 파일(L-13): 그 한 장만. 동영상이면 플레이어.
            if (foreign.mime?.startsWith("video/") == true) {
                VideoPlayerPage(foreign.uri, Uri.parse(foreign.uri), current = true, onTap = { chromeVisible = !chromeVisible }) {}
            } else {
                ForeignPhoto(foreign, onTap = { chromeVisible = !chromeVisible })
            }
        } else if (start != null && pages.itemCount > 0) {
            LaunchedEffect(Unit) { ViewerOpenTrace.endPhase(ViewerOpenTrace.DATA) }
            val pager = rememberPagerState(initialPage = start.coerceIn(0, pages.itemCount - 1)) { pages.itemCount }
            LaunchedEffect(pager, pages) {
                // 자리 번호뿐 아니라 그 자리의 항목까지 본다: 지우면 같은 번호에 다음 사진이 들어오는데
                // 번호만 보면 현재 항목이 지운 사진에 묶여 막대가 사라진다.
                snapshotFlow { pager.settledPage.let { i -> pages.itemSnapshotList.getOrNull(i)?.ref } }
                    .distinctUntilChanged()
                    .collect { ref ->
                        if (ref != null) {
                            viewModel.onPage(ref)
                            settledRef = ref
                            containerTransform?.viewerRef = ref
                        }
                    }
            }
            LaunchedEffect(pager.settledPage) { zoomPercent = null }
            LaunchedEffect(pager) { snapshotFlow { pager.settledPage + 1 to pager.pageCount }.collect { position = it } }
            LaunchedEffect(pager, pages) {
                snapshotFlow { pager.isScrollInProgress to pages.itemSnapshotList.getOrNull(pager.currentPage)?.ref }
                    .collect { (moving, ref) -> pagerMoving = moving; pagerRef = ref }
            }
            LaunchedEffect(trashedRef) {
                val gone = trashedRef ?: return@LaunchedEffect
                val stillThere = withTimeoutOrNull(600) {
                    snapshotFlow { pages.itemSnapshotList.getOrNull(pager.settledPage)?.ref }.first { it != gone }
                } == null
                if (stillThere) {
                    val i = pager.settledPage
                    when {
                        i + 1 < pages.itemCount -> pager.animateScrollToPage(i + 1)
                        i > 0 -> pager.animateScrollToPage(i - 1)
                        else -> nav.back()
                    }
                }
                trashedRef = null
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
                        current = pager.currentPage == index,
                        originalLongPx = maxOf(page.width, page.height).takeIf { it > 0 },
                        onZoomPercent = { if (pager.settledPage == index) zoomPercent = it },
                        brokenName = { viewModel.displayName(page.ref) },
                        openElsewhere = { context.openElsewhere(MediaImages.contentUri(page.ref), page.mime) },
                    )
                }
            }
        } else if (tapped != null) {
            // 목록 준비 전: 누른 사진 한 장. 같은 요청(메모리 캐시 키)이라 페이저로 바뀌어도 다시 불러오지 않는다.
            if (tapped.kind == MediaKind.VIDEO) {
                MediaThumbnail(tapped, sizePx = MediaImages.LARGE, modifier = Modifier.fillMaxSize())
                LaunchedEffect(Unit) { withFrameNanos { }; ViewerOpenTrace.end() }
            } else {
                ZoomablePhoto(
                    MediaImages.contentUri(tapped),
                    placeholderKey = MediaImages.thumbnailKey(tapped),
                    onTap = { chromeVisible = !chromeVisible },
                    // 목록 준비 전에 확대해도 아래로 밀어 닫히지 않게(리뷰 14).
                    onZoomedChange = { zoomed = it },
                )
            }
        }

        }

        ZoomBadge(zoomPercent, Modifier.align(Alignment.TopCenter))

        val m = motion
        val motionRef = playingMotion
        if (m != null && motionRef != null && motionRef == item?.ref) {
            MotionOverlay(motionRef, m, onEnd = { playingMotion = null })
        }

        val current = item
        AnimatedVisibility(chromeVisible || showInfo, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            // 고르기·검토에서 연 뷰어(2B-16): "2/3 · 오전 7:23:29" + 아래 줄 "1/250 ƒ/2.8 ISO 400"(연속 촬영을 가른다).
            // 그 밖: 한 줄 짧은 날짜만(S2-23), 시각은 정보 패널 첫 줄에 있다.
            val pickHeader = reviewKeep != null && current != null
            val pos = position
            PotoqTopBar(
                title = when {
                    current == null -> ""
                    pickHeader && pos != null -> "${pos.first}/${pos.second} · ${PotoqFormat.timeSeconds(current.takenAt)}"
                    pickHeader -> PotoqFormat.timeSeconds(current.takenAt)
                    else -> PotoqFormat.dateShort(current.takenAt)
                },
                subtitle = if (pickHeader) shot.joinToString(" ").ifEmpty { null } else null,
                // M13 RAW(2B-18): 날짜 오른쪽에 같은 알약.
                titleContent = if (current?.isRaw == true) {
                    {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f, fill = false)) {
                                Text(
                                    when {
                                        pickHeader && pos != null -> "${pos.first}/${pos.second} · ${PotoqFormat.timeSeconds(current.takenAt)}"
                                        pickHeader -> PotoqFormat.timeSeconds(current.takenAt)
                                        else -> PotoqFormat.dateShort(current.takenAt)
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                )
                                if (pickHeader && shot.isNotEmpty()) Text(shot.joinToString(" "), style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.width(8.dp))
                            app.potoq.core.designsystem.component.RawBadge()
                        }
                    }
                } else {
                    null
                },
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

        AnimatedVisibility(chromeVisible && !showInfo && current != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            val shown = current ?: return@AnimatedVisibility
            val ref = shown.ref
            // 페이저가 없으면(다른 앱 파일·목록 준비 전) pagerRef 는 null: 그때는 그대로.
            val ready = !pagerMoving && (pagerRef == null || pagerRef == ref)
            val keepSet = reviewKeep
            if (keepSet != null) {
                // 정리 검토·고르기에서 연 뷰어(2B-03): 동작 막대 대신 토글 하나 — 36dp DeleteCheck + "지우기".
                // 체크 = 지울 사진. 크게 보는 화면이라 사진은 흐리지 않는다. 바꾸면 검토 화면 표지에 그대로.
                val delete = ref !in keepSet
                val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                Box(
                    Modifier.fillMaxWidth().background(PotoqTheme.colors.photoScrimBottom).navigationBarsPadding().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .toggleable(value = delete, role = androidx.compose.ui.semantics.Role.Checkbox) {
                                if (ready) {
                                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick)
                                    viewModel.setReviewKeep(ref, keep = !it)
                                }
                            }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        app.potoq.core.designsystem.component.DeleteCheck(delete, size = 36.dp)
                        Text(stringResource(R.string.v_review_discard), color = Color.White, style = MaterialTheme.typography.titleSmall)
                    }
                }
                return@AnimatedVisibility
            }
            val similarState = features?.similar
            SelectionActionBar(
                containerColor = PotoqTheme.colors.photoScrimBottom,
                modifier = Modifier.navigationBarsPadding(),
                actions = if (trashContext) {
                    listOf(
                        BarAction(stringResource(R.string.v_restore), PotoqIcons.Restore, { if (ready) viewModel.restore(ref) }),
                        BarAction(stringResource(R.string.v_delete_forever), PotoqIcons.DeleteForever, { if (ready) confirmForever = true }, danger = true),
                    )
                } else {
                    listOf(
                        BarAction(stringResource(R.string.v_share), PotoqIcons.Share, { viewModel.share(ref) }),
                        BarAction(stringResource(R.string.v_edit), PotoqIcons.Edit, { context.edit(shown) }, enabled = shown.kind == MediaKind.IMAGE),
                        BarAction(
                            stringResource(R.string.v_similar),
                            PotoqIcons.Similar,
                            {
                                // 분석 파일을 받는 중이면 진행률만 짧게(SC-02), 아직 안 받았으면 받기 화면으로.
                                val pct = when (val m = modelState) {
                                    is ModelState.Downloading -> m.fraction
                                    is ModelState.Paused -> m.fraction
                                    is ModelState.WaitingForWifi -> if (m.totalBytes > 0) m.bytesDone.toFloat() / m.totalBytes else 0f
                                    else -> null
                                }
                                when {
                                    similarState != FeatureState.NEEDS_MODEL -> nav.openSimilar(ref)
                                    pct != null -> scope.launch { chrome.snackbar.showSnackbar(similarWaitFmt.format("${PotoqFormat.percent(pct)}%")) }
                                    else -> nav.openAnalysis()
                                }
                            },
                        ),
                        BarAction(stringResource(R.string.v_delete), PotoqIcons.Delete, { if (ready) viewModel.trash(ref) }),
                    )
                },
            )
        }

        if (current != null && (showInfo || reveal.value > 0f)) {
            InfoPanel(
                item = current,
                reveal = reveal.value,
                heightPx = panelHeightPx,
                onDrag = { dy -> scope.launch { reveal.snapTo((reveal.value - dy / panelHeightPx).coerceIn(0f, 1f)) } },
                onDragStopped = { v ->
                    val open = if (kotlin.math.abs(v) > 800f) v < 0 else reveal.value > 0.5f
                    if (open == showInfo) scope.launch { reveal.animateTo(if (open) 1f else 0f) } else showInfo = open
                },
                viewModel = viewModel,
                nav = nav,
                onDismiss = { showInfo = false },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * 0.62f),
            )
        }
    }

    BackHandler(showInfo) { showInfo = false }
    val current = item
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
private fun ZoomablePhoto(
    /** MediaStore 사진은 content:// [Uri], 다른 앱 파일은 [ForeignImage]. */
    uri: Any,
    placeholderKey: String?,
    onTap: () -> Unit,
    onZoomedChange: (Boolean) -> Unit = {},
    current: Boolean = true,
    /** 원본 긴 변(px). 모르면 null: % 표지 없음. */
    originalLongPx: Int? = null,
    /** 확대 비율(%) 알림. 확대 안 했거나 모르면 null. */
    onZoomPercent: (Int?) -> Unit = {},
    /** 열 수 없을 때 보일 파일 이름(실패했을 때만 부른다). 모르면 null. */
    brokenName: (suspend () -> String?)? = null,
    /** 열 수 없을 때 [다른 앱으로 열기]. null 이면 버튼 없음. */
    openElsewhere: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val zoomState = rememberZoomableState(zoomSpec = StepsZoomSpec)
    val currentOnZoomedChange by rememberUpdatedState(onZoomedChange)
    LaunchedEffect(zoomState) {
        snapshotFlow { (zoomState.zoomFraction ?: 0f) > 0.01f }.collect { currentOnZoomedChange(it) }
    }
    // 열 수 없는 파일(권한 회수·읽기 오류·깨진 파일): 검은 화면 대신 깨진 사진 표지(M12). 앱은 죽지 않는다(2.6).
    var failed by remember(uri) { mutableStateOf(false) }
    val request = remember(uri, placeholderKey) {
        ImageRequest.Builder(context)
            .data(uri)
            .apply { placeholderKey?.let { placeholderMemoryCacheKey(MemoryCache.Key(it)) } }
            .listener(onError = { _, _ -> failed = true })
            .build()
    }
    val imageState = rememberZoomableImageState(zoomState)
    if (current) remember { ViewerOpenTrace.beginPhase(ViewerOpenTrace.IMAGE); true }
    if (current) LaunchedEffect(imageState) {
        // viewer.open 끝: 현재 페이지 원본이 화면에 올라간 다음 프레임(옆 페이지 미리 불러오기는 끝내지 않는다).
        snapshotFlow { imageState.isImageDisplayedInFullQuality }.first { it }
        withFrameNanos { }
        ViewerOpenTrace.end()
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    ZoomableAsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier.fillMaxSize().onSizeChanged { viewport = it },
        state = imageState,
        onClick = { onTap() },
        onDoubleClick = remember { FitCoverTwice { viewport } },
    )
    ZoomPercentReporter(zoomState, originalLongPx, onZoomPercent)
    if (failed) BrokenPhoto(brokenName, openElsewhere)
}

/**
 * 다른 앱이 연 사진 한 장(L-13). 보낸 앱의 provider 는 믿지 않는다(보안 c2 #4): 한도 있는 Fetcher(10 s / 64 MB,
 * core:media)로만 읽는다. 열 수 없을 때(2B-11): 깨진 사진 + 파일 이름 + [다른 앱으로 열기]. 이름은 실패했을 때만 묻는다.
 */
@Composable
internal fun ForeignPhoto(foreign: ViewerContext.Foreign, onTap: () -> Unit) {
    val context = LocalContext.current
    ZoomablePhoto(
        ForeignImage(foreign.uri),
        placeholderKey = null,
        onTap = onTap,
        brokenName = { context.foreignDisplayName(Uri.parse(foreign.uri)) },
        openElsewhere = { context.openElsewhere(Uri.parse(foreign.uri), foreign.mime) },
    )
}

/** 열 수 없는 사진 화면 시험용 태그(androidTest). */
internal const val BROKEN_PHOTO_TAG = "broken_photo"

/** 열 수 없는 사진(2B-11): 깨진 사진 모양, 파일 이름(가운데 줄임), [다른 앱으로 열기]. 검은 빈 화면 없음. */
@Composable
private fun BrokenPhoto(name: (suspend () -> String?)?, openElsewhere: (() -> Unit)?) {
    val shown by produceState<String?>(null, name) { value = runCatching { name?.invoke() }.getOrNull()?.let(::cleanName) }
    Column(
        Modifier.fillMaxSize().testTag(BROKEN_PHOTO_TAG).padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(PotoqIcons.BrokenImage, null, tint = Color.White, modifier = Modifier.size(56.dp))
        shown?.let {
            Spacer(Modifier.height(12.dp))
            PotoqFileNameText(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
        }
        if (openElsewhere != null) {
            Spacer(Modifier.height(24.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = openElsewhere,
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
            ) {
                Icon(PotoqIcons.OpenWith, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.v_open_with))
            }
        }
    }
}

/**
 * 원본 픽셀 대비 배율(리뷰 9): 화면에 그려진 사진의 긴 변(transformedContentBounds) / 원본 긴 변(MediaItem 폭·높이).
 * 디코딩한 비트맵 크기나 콘텐츠 레이아웃 크기와 무관하다(줄여 읽은 비트맵·가짜 이미지·서브샘플링 모두 같은 답).
 * 원본을 모르거나 아직 배치 전이면 null.
 */
private fun ZoomableState.originalScale(originalLongPx: Int?): Float? {
    if (!contentTransformation.isSpecified) return null
    val r = transformedContentBounds
    return ZoomMath.originalScale(maxOf(r.width, r.height), originalLongPx)
}

/**
 * 두 번 탭(0.9.2): 맞춤 → 꽉 채움(빈 띠 없음) → 꽉 채움 × 2 → 맞춤. 사진마다 같은 규칙([ZoomSteps]).
 * 손가락으로 확대한 뒤에는 지금 배율보다 큰 다음 단계로, 이미 마지막 단계 이상이면 맞춤으로. 누른 곳을 중심으로(가장자리에서 멈춘다).
 */
private class FitCoverTwice(private val viewport: () -> IntSize) : DoubleClickToZoomListener {
    override suspend fun onDoubleClick(state: ZoomableState, centroid: Offset) {
        if (!state.contentTransformation.isSpecified) return
        val current = state.contentTransformation.scaleMetadata.userZoom
        // 맞춤 대비 꽉 채움 배율: 화면에 그려진 사진의 비율과 사진 칸(뷰포트) 비율로 구한다.
        val r = state.transformedContentBounds
        val v = viewport()
        val target = ZoomSteps.next(current, ZoomSteps.coverRatio(r.width, r.height, v.width.toFloat(), v.height.toFloat()))
        if (target <= 1f) state.resetZoom() else state.zoomTo(zoomFactor = target, centroid = centroid)
    }
}

/**
 * 최대 확대: 기존 8배(원본 픽셀 기준, telephoto 권장 규칙 그대로) 이상이면서 꽉 채움 × 2 까지는 반드시 닿게.
 * 파노라마처럼 cover 가 큰 사진도 마지막 단계가 잘리지 않는다.
 */
private val StepsZoomSpec = object : DynamicZoomSpec {
    private val base = ZoomSpec(maxZoomFactor = 8f)
    override fun DynamicZoomSpecScope.compute(inputs: DynamicZoomSpecInputs): ZoomSpec {
        val unscaled = inputs.unscaledContentSize
        val fitted = inputs.scaledContentBounds
        val viewport = inputs.paddedViewportBounds
        if (unscaled.isUnspecified || unscaled.maxDimension <= 0f || fitted.isEmpty) return base
        // 맞춤 배율(원본 대비). telephoto 권장: 맞춤이 원본보다 크면(작은 사진) 최대도 그만큼 올린다.
        val fitScale = fitted.size.maxDimension / unscaled.maxDimension
        val recommended = 8f * maxOf(1f, fitScale)
        val cover = ZoomSteps.coverRatio(fitted.width, fitted.height, viewport.width, viewport.height)
        val needed = fitScale * ZoomSteps.requiredMaxZoom(cover)
        return ZoomSpec(maxZoomFactor = maxOf(recommended, needed))
    }
}

/**
 * 확대 비율(%)을 화면 쪽에 알린다. 표지 자체는 뷰어 맨 위 겹(페이저 밖, [ZoomBadge])이 그린다(B-M7: 페이지 안에 두면
 * 확대한 사진 겹에 가려 보이지 않았다). 원본을 모르면 알리지 않는다. 숫자가 바뀔 때만 알린다.
 */
@Composable
private fun ZoomPercentReporter(state: ZoomableState, originalLongPx: Int?, onPercent: (Int?) -> Unit) {
    if (originalLongPx == null) return
    val currentOnPercent by rememberUpdatedState(onPercent)
    LaunchedEffect(state, originalLongPx) {
        snapshotFlow { ZoomMath.percent((state.zoomFraction ?: 0f) > 0.01f, state.originalScale(originalLongPx)) }
            .distinctUntilChanged()
            .collect { currentOnPercent(it) }
    }
}

/** 확대 비율 표지 시험용 태그(androidTest). */
internal const val ZOOM_BADGE_TAG = "zoom_badge"

/**
 * 확대 비율 표지: 숫자가 바뀌는 동안과 그 뒤 1초만. 뷰어 맨 위 겹에서 위 막대 바로 아래.
 * 숫자는 원본 픽셀 대비(100% = 원본 크기). null 이면 숨긴다.
 */
@Composable
internal fun ZoomBadge(percent: Int?, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(percent ?: 100) }
    LaunchedEffect(percent) {
        if (percent == null) { visible = false; return@LaunchedEffect }
        // 디버그 logcat(Potoq/Viewer): QA 가 화면 없이 표지가 떴는지 본다. 숫자만.
        if (!visible) app.potoq.core.common.log.PotoqLog.d("Viewer") { "zoom badge $percent%" }
        shown = percent
        visible = true
        kotlinx.coroutines.delay(1_000)
        visible = false
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
        modifier = modifier.statusBarsPadding().padding(top = 72.dp),
    ) {
        Text(
            "$shown%",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .testTag(ZOOM_BADGE_TAG)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** 동영상: 이 페이지가 화면에 있을 때만 플레이어를 만든다. 처음엔 썸네일 + 재생 버튼. */
@Composable
@androidx.annotation.OptIn(UnstableApi::class) // PlayerSurface(media3-ui-compose)
private fun VideoPage(item: MediaItem, current: Boolean, onTap: () -> Unit) {
    VideoPlayerPage(item.ref, MediaImages.contentUri(item.ref), current, onTap) {
        // 미리 보기도 재생 화면(FittedPlayerSurface)과 같이 원본 비율로 화면 안에 맞춘다: 재생 전·중·후 같은 틀.
        MediaThumbnail(item.ref, sizePx = MediaImages.LARGE, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** 동영상 한 페이지. [poster] = 재생 전·재생 실패 때 그림(다른 앱이 연 동영상은 없음). */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun VideoPlayerPage(key: Any, uri: Uri, current: Boolean, onTap: () -> Unit, poster: @Composable () -> Unit) {
    val context = LocalContext.current
    if (current) LaunchedEffect(Unit) { withFrameNanos { }; ViewerOpenTrace.end() } // 동영상은 첫 화면(썸네일)까지
    var started by remember(key) { mutableStateOf(false) }
    if (!current) started = false
    Box(Modifier.fillMaxSize().clickable(onClick = onTap), contentAlignment = Alignment.Center) {
        if (started) {
            val player = remember(key) {
                localPlayer(context, uri).apply {
                    repeatMode = Player.REPEAT_MODE_OFF
                    prepare()
                    playWhenReady = true
                }
            }
            var playing by remember(player) { mutableStateOf(true) }
            var failed by remember(player) { mutableStateOf(false) }
            DisposableEffect(player) {
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        playing = isPlaying
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        failed = true
                    }
                }
                player.addListener(listener)
                onDispose {
                    player.removeListener(listener)
                    player.release()
                }
            }
            // 홈·화면 끄기·다른 앱: 멈춘다(돌아와도 자동으로 이어 틀지 않는다).
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
            if (failed) {
                // 재생할 수 없는 파일: 검은 화면 대신 썸네일 + 깨진 표시.
                poster()
                Icon(PotoqIcons.BrokenImage, null, tint = Color.White, modifier = Modifier.size(56.dp))
            } else {
                FittedPlayerSurface(player, SURFACE_TYPE_SURFACE_VIEW)
                PlayButton(playing) { if (player.isPlaying) player.pause() else player.play() }
            }
        } else {
            poster()
            PlayButton(false) { started = true }
        }
    }
}

/**
 * 움직이는 사진: 사진 위에서 동영상 구간을 한 번 재생하고 사라진다(끝나면 사진으로). 누르면 멈춤.
 *
 * TextureView 로 그린다(0.9.2). SurfaceView 는 앱 창 *아래* 별도 층에 그려지고 창에 구멍을 뚫어야 보이는데, 이 겹은 사진 겹 위에
 * 따로 놓여 있어서 구멍이 사진(telephoto 타일·페이저 층)을 뚫지 못하면 소리만 나고 화면은 사진 그대로였다.
 * TextureView 는 보통 뷰처럼 Compose 순서대로 사진 위에 합성된다. 첫 프레임이 그려질 때까지는 비어(투명) 사진이 그대로 보이고,
 * 그 뒤 뷰어 배경 위에 원본 비율로 맞춰 보인다.
 */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun MotionOverlay(ref: MediaRef, motion: MotionVideo, onEnd: () -> Unit) {
    val context = LocalContext.current
    val player = remember(ref, motion) {
        localPlayer(context, MediaImages.contentUri(ref), motion.offset to motion.length).apply {
            prepare()
            playWhenReady = true
        }
    }
    var firstFrame by remember(player) { mutableStateOf(false) }
    val currentOnEnd by rememberUpdatedState(onEnd)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) currentOnEnd()
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
                PotoqLog.d("Viewer") { "motion first frame ${player.videoSize.width}x${player.videoSize.height}" }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // 진단(디버그 logcat): 동영상 트랙이 골라졌는지. 소리만 나면 여기서 video=none.
                val video = tracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && it.isSelected }
                    ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                PotoqLog.d("Viewer") { "motion tracks video=${video?.sampleMimeType ?: "none"} ${video?.width}x${video?.height} groups=${tracks.groups.size}" }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                PotoqLog.d("Viewer") { "motion error ${error.errorCodeName}" }
                currentOnEnd()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onEnd() }
    Box(
        Modifier
            .fillMaxSize()
            // 첫 프레임 전: 배경 없음 + 빈 TextureView(투명) → 사진이 그대로 보인다. 그 뒤 뷰어 배경 위 동영상.
            .background(if (firstFrame) PotoqTheme.colors.viewerBackground else Color.Transparent)
            .clickable(onClick = onEnd),
    ) {
        FittedPlayerSurface(player, SURFACE_TYPE_TEXTURE_VIEW)
    }
}

/**
 * 동영상 면을 원본 비율 그대로 화면 안에 맞춘다(0.9.2: 전엔 화면 가득 늘어났다). 남는 곳은 뒤 배경이 보인다.
 * 비율은 media3 [androidx.media3.common.VideoSize](폭·높이·픽셀 비율, 회전)로, 바뀌면 다시 잰다. 화면 회전은 레이아웃이 다시 맞춘다.
 */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun FittedPlayerSurface(player: Player, surfaceType: Int) {
    var size by remember(player) { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                size = videoSize
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    @Suppress("DEPRECATION") // unappliedRotationDegrees: API 21+ 에서는 늘 0 이지만 남아 있으면 반영한다.
    val aspect = VideoFit.aspect(size.width, size.height, size.pixelWidthHeightRatio, size.unappliedRotationDegrees)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PlayerSurface(
            player = player,
            modifier = if (aspect != null) Modifier.aspectRatio(aspect) else Modifier.fillMaxSize(),
            surfaceType = surfaceType,
        )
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
/**
 * 정보 패널(DESIGN_SYSTEM InfoPanel): 모달이 아닌 끌어 올리는 패널. 열리면 사진이 위로 밀리고 위 막대는 그대로.
 * 손잡이·제목 줄을 끌어 내리거나 사진을 아래로 쓸면 닫힌다.
 */
@Composable
private fun InfoPanel(
    item: MediaItem,
    reveal: Float,
    heightPx: Float,
    onDrag: (Float) -> Unit,
    onDragStopped: (velocity: Float) -> Unit,
    viewModel: ViewerViewModel,
    nav: ViewerNav,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val info by viewModel.info.collectAsStateWithLifecycle()
    val memo by viewModel.memo.collectAsStateWithLifecycle()
    val dragState = rememberDraggableState { onDrag(it) }
    Surface(
        shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.graphicsLayer { translationY = (1f - reveal) * heightPx },
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .draggable(dragState, Orientation.Vertical, onDragStopped = { onDragStopped(it) })
                    .padding(horizontal = 16.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
                }
                Text(PotoqFormat.dateTimeLong(item.takenAt), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(info.similar, key = { "${it.ref.kind}:${it.ref.id}" }) { s ->
                            Box(Modifier.size(80.dp).clip(MaterialTheme.shapes.medium).background(PotoqTheme.colors.photoPlaceholder)) {
                                MediaThumbnail(s.ref, sizePx = MediaImages.SMALL)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val size = "${PotoqFormat.resolution(item.width, item.height)} · ${PotoqFormat.bytes(item.sizeBytes)}" +
                    (item.durationMs?.let { " · ${PotoqFormat.duration(it)}" } ?: "")
                val d = info.details
                InfoRow(PotoqIcons.Image, d?.displayName ?: size, if (d != null) size else null, fileName = d != null, numeric = d == null)
                d?.let {
                    InfoRow(PotoqIcons.Folder, stringResource(R.string.v_folder, it.folderName))
                    // 촬영 정보(S2-50): 값이 없으면 줄도 없다.
                    val camera = PotoqFormat.camera(it.cameraMake, it.cameraModel)
                    val lens = it.lensModel?.trim()?.ifEmpty { null }
                    (camera ?: lens)?.let { title -> InfoRow(PotoqIcons.Camera, title, if (camera != null) lens else null) }
                    PotoqFormat.exposure(it.fNumber, it.exposureTimeS, it.focalLengthMm, it.focalLength35mm, it.iso)
                        ?.let { line -> InfoRow(PotoqIcons.Exposure, line, numeric = true) }
                    val lat = it.latitude
                    val lon = it.longitude
                    when {
                        lat != null && lon != null -> LocationRow(lat, lon)
                        it.hasLocation -> InfoRow(PotoqIcons.Place, stringResource(R.string.v_has_location))
                        else -> InfoRow(PotoqIcons.LocationOff, stringResource(R.string.v_no_location))
                    }
                }
                info.sent.forEach { r ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PotoqIcons.Sent, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.v_sent_history), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${r.targetLabel} · ${PotoqFormat.date(r.sentAt)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.deleteSentRecord(r.id) }) {
                            Icon(PotoqIcons.Close, stringResource(R.string.v_delete_record))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 좌표 줄(S2-53). 지도 앱이 있을 때만 버튼. 누를 때만 geo: 를 다른 앱에 넘긴다(포토크는 네트워크를 쓰지 않는다).
 * 좌표는 로그·사용 기록에 남기지 않는다.
 */
@Composable
private fun LocationRow(latitude: Double, longitude: Double) {
    val context = LocalContext.current
    val geo = remember(latitude, longitude) { PotoqFormat.coordinates(latitude, longitude).replace(" ", "") }
    val intent = remember(geo) { Intent(Intent.ACTION_VIEW, Uri.parse("geo:$geo?q=$geo")) }
    val hasMapApp = remember(intent) {
        runCatching { context.packageManager.queryIntentActivities(intent, 0).isNotEmpty() }.getOrDefault(false)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(PotoqIcons.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(16.dp))
        // 좌표는 줄이지 않는다(3.5 예외 4). 글꼴이 커서 한 줄에 안 들어가면 버튼이 아래 줄로.
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(PotoqFormat.coordinates(latitude, longitude), style = MaterialTheme.typography.bodyLarge)
            if (hasMapApp) {
                TextButton(onClick = { runCatching { context.startActivity(intent) } }) {
                    Text(stringResource(R.string.v_open_map))
                }
            }
        }
    }
}

@Composable
private fun InfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    fileName: Boolean = false,
    /** 숫자만 있는 줄(촬영 값·해상도·용량): 줄이지 않고 줄바꿈(DESIGN_SYSTEM 3.5 예외 4). */
    numeric: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            // 길면 앞과 끝을 남긴다(DESIGN_SYSTEM 3.5). 파일 이름은 확장자와 뒤 10자를 고정.
            if (fileName) {
                PotoqFileNameText(title, style = MaterialTheme.typography.bodyLarge)
            } else if (numeric) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** 사진 속 글자: 줄 목록(누르면 그 글자로 찾기), 모두 복사. */
@Composable
private fun TextSheet(blocks: OcrBlocks, onSearch: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    PotoqSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.v_text_lines, blocks.lines.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { context.copy(blocks.fullText); onDismiss() }) {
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

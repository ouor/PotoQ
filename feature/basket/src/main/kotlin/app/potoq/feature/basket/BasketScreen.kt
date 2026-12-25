package app.potoq.feature.basket

import android.app.DownloadManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.BasketItem
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.ShareShortcutRow
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.showUndo
import app.potoq.core.designsystem.component.showWithAction
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaItem
import app.potoq.core.model.ShareTarget
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.rememberPlatformRequestLauncher
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class BasketNav(val back: () -> Unit, val openAlbum: (albumId: Long) -> Unit)

/**
 * SC-10 바구니: 뒤로 "바구니 7장" [비우기] / 2열 순서 카드(길게 눌러 끌기) /
 * 하단 고정: 위치 정보 빼기 스위치 · 최근 보낸 앱 · [7장 보내기] · [PDF로 만들기] [앨범으로 저장].
 */
@Composable
fun BasketScreen(nav: BasketNav, viewModel: BasketViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val targets by viewModel.recentTargets.collectAsStateWithLifecycle()
    val strip by viewModel.stripLocation.collectAsStateWithLifecycle()
    val pdf by viewModel.pdf.collectAsStateWithLifecycle()
    val chrome = LocalAppChrome.current
    val context = LocalContext.current
    var saveSheet by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberPlatformRequestLauncher { viewModel.onLaunched() }
    val sentFmt = stringResource(R.string.basket_sent, "%1\$s", "%2\$s")
    val sentClear = stringResource(R.string.basket_sent_clear)
    val cleared = stringResource(R.string.basket_cleared)
    val undo = stringResource(app.potoq.core.designsystem.R.string.ds_undo)
    val savedFmt = stringResource(R.string.basket_saved_album, "%s")
    val view = stringResource(R.string.basket_view)
    val pdfSaved = stringResource(R.string.pdf_saved)
    val pdfOpen = stringResource(R.string.pdf_open)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is BasketEvent.Launch -> launcher.launch(e.request)
                is BasketEvent.Sent ->
                    if (chrome.snackbar.showWithAction(sentFmt.format(e.target.label, PotoqFormat.photos(e.count)), sentClear)) viewModel.clear()
                is BasketEvent.Cleared -> if (chrome.snackbar.showUndo(cleared, undo)) viewModel.restore(e.previous)
                is BasketEvent.SavedAlbum -> if (chrome.snackbar.showWithAction(savedFmt.format(e.name), view)) nav.openAlbum(e.id)
                BasketEvent.PdfSaved -> if (chrome.snackbar.showWithAction(pdfSaved, pdfOpen)) {
                    runCatching { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
    }

    val list = items ?: return
    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(R.string.basket_title),
            subtitle = if (list.isEmpty()) null else "${PotoqFormat.photos(list.size)} · ${PotoqFormat.bytes(list.sumOf { it.sizeBytes })}",
            onBack = nav.back,
            actions = {
                if (list.isNotEmpty()) TextButton(onClick = viewModel::clear) { Text(stringResource(R.string.basket_clear)) }
            },
        )
        if (list.isEmpty()) {
            EmptyState(PotoqIcons.Basket, stringResource(R.string.basket_empty), modifier = Modifier.weight(1f))
            return@Column
        }
        ReorderGrid(list, viewModel::move, viewModel::remove, Modifier.weight(1f))
        BasketFooter(
            count = list.size,
            strip = strip,
            onStrip = viewModel::setStrip,
            targets = targets,
            onTarget = viewModel::sendTo,
            onSend = viewModel::send,
            onPdf = viewModel::openPdf,
            onSaveAlbum = { saveSheet = true },
        )
    }

    if (saveSheet) {
        val month = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM")) }
        NameSheet(
            title = stringResource(R.string.basket_save_album),
            initial = stringResource(R.string.basket_album_name, month),
            confirm = stringResource(R.string.basket_save),
            onConfirm = { saveSheet = false; viewModel.saveAsAlbum(it) },
            onDismiss = { saveSheet = false },
        )
    }
    pdf?.let { stage -> PdfSheet(stage, list.size, viewModel) }
}

/** 2열 순서 카드. 길게 눌러 끌면 자리를 바꾸고, 놓을 때 저장한다. TalkBack: 앞으로/뒤로 옮기기. */
@Composable
private fun ReorderGrid(items: List<MediaItem>, onMove: (Int, Int) -> Unit, onRemove: (MediaItem) -> Unit, modifier: Modifier) {
    val state = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    // 끄는 동안은 화면 안 목록 순서만 바꾸고, 놓을 때 한 번 move(from, to).
    val local = remember { mutableStateListOf<MediaItem>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragStart by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(items) {
        if (dragKey == null) {
            local.clear()
            local.addAll(items)
        }
    }
    val latestMove by rememberUpdatedState(onMove)
    val frontLabel = stringResource(R.string.basket_move_front)
    val backLabel = stringResource(R.string.basket_move_back)

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = state,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.pointerInput(Unit) {
            detectDragGesturesAfterLongPress(
                onDragStart = { pos ->
                    val hit = state.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                        pos.x >= info.offset.x && pos.x < info.offset.x + info.size.width &&
                            pos.y >= info.offset.y && pos.y < info.offset.y + info.size.height
                    }
                    if (hit != null) {
                        dragKey = hit.key as String
                        dragStart = hit.index
                        dragOffset = Offset.Zero
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                },
                onDrag = { change, amount ->
                    val key = dragKey ?: return@detectDragGesturesAfterLongPress
                    change.consume()
                    dragOffset += amount
                    val cur = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@detectDragGesturesAfterLongPress
                    val center = Offset(cur.offset.x + dragOffset.x + cur.size.width / 2f, cur.offset.y + dragOffset.y + cur.size.height / 2f)
                    val target = state.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                        info.key != key &&
                            center.x >= info.offset.x && center.x < info.offset.x + info.size.width &&
                            center.y >= info.offset.y && center.y < info.offset.y + info.size.height
                    }
                    if (target != null) {
                        val from = cur.index
                        val to = target.index
                        local.add(to, local.removeAt(from))
                        // 자리가 바뀐 만큼 손가락 기준 위치를 되돌린다.
                        dragOffset += Offset((cur.offset.x - target.offset.x).toFloat(), (cur.offset.y - target.offset.y).toFloat())
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                },
                onDragEnd = {
                    val key = dragKey
                    val end = local.indexOfFirst { it.key == key }
                    if (key != null && end >= 0 && end != dragStart) latestMove(dragStart, end)
                    dragKey = null
                    dragOffset = Offset.Zero
                },
                onDragCancel = {
                    dragKey = null
                    dragOffset = Offset.Zero
                    local.clear()
                    local.addAll(items)
                },
            )
        },
    ) {
        itemsIndexed(local, key = { _, it -> it.key }) { i, item ->
            val dragging = dragKey == item.key
            BasketItem(
                order = i + 1,
                onRemove = { onRemove(item) },
                dragging = dragging,
                modifier = Modifier
                    .then(if (dragging) Modifier.zIndex(1f).graphicsLayer { translationX = dragOffset.x; translationY = dragOffset.y } else Modifier.animateItem())
                    .semantics {
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction(frontLabel) { latestMove(i, i - 1); true } else null,
                            if (i < local.lastIndex) CustomAccessibilityAction(backLabel) { latestMove(i, i + 1); true } else null,
                        )
                    },
            ) {
                MediaThumbnail(item.ref, sizePx = MediaImages.LARGE)
                // 동영상은 길이 표지(PDF 에는 첫 장면 한 쪽으로 들어간다).
                item.durationMs?.let { ms ->
                    app.potoq.core.designsystem.component.PhotoBadge(
                        PotoqFormat.duration(ms),
                        app.potoq.core.designsystem.icon.PotoqIcons.Video,
                        Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BasketFooter(
    count: Int,
    strip: Boolean,
    onStrip: (Boolean) -> Unit,
    targets: List<ShareTarget>,
    onTarget: (ShareTarget) -> Unit,
    onSend: () -> Unit,
    onPdf: () -> Unit,
    onSaveAlbum: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(PotoqIcons.LocationOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.basket_strip_location), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    Switch(checked = strip, onCheckedChange = onStrip)
                }
                if (targets.isNotEmpty()) {
                    ShareShortcutRow(targets.map { it.label }, { onTarget(targets[it]) }) { i -> AppIcon(targets[i]) }
                }
                PotoqBigButton(stringResource(R.string.basket_send, PotoqFormat.photos(count)), onSend)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPdf, modifier = Modifier.weight(1f)) {
                        Icon(PotoqIcons.Pdf, null, Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.basket_pdf))
                    }
                    FilledTonalButton(onClick = onSaveAlbum, modifier = Modifier.weight(1f)) {
                        Icon(PotoqIcons.AddToAlbum, null, Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.basket_save_album))
                    }
                }
            }
        }
    }
}

/** 설치된 앱 아이콘. 없으면(가짜 데이터·지워진 앱) 첫 글자 원. */
@Composable
private fun AppIcon(target: ShareTarget) {
    val context = LocalContext.current
    val bitmap: ImageBitmap? = remember(target.packageName) {
        runCatching {
            val d = context.packageManager.getApplicationIcon(target.packageName)
            val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 96, 96)
            d.draw(Canvas(b))
            b.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(bitmap, null, Modifier.fillMaxSize())
    } else {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(target.label.take(1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun NameSheet(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit, subtitle: String? = null) {
    var name by rememberSaveable { mutableStateOf(initial) }
    ConfirmSheet(
        title = title,
        subtitle = subtitle,
        onDismissRequest = onDismiss,
        body = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        },
        actions = { SheetPrimaryButton(confirm, { onConfirm(name.trim()) }, enabled = name.isNotBlank()) },
    )
}

/** PDF 시트: "PDF로 만들기 / A4 · 7쪽" 이름 → 진행 "3 / 7쪽" → [Download에 저장] [공유]. */
@Composable
private fun PdfSheet(stage: PdfStage, pages: Int, viewModel: BasketViewModel) {
    when (stage) {
        PdfStage.Naming -> {
            val month = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM")) }
            NameSheet(
                title = stringResource(R.string.basket_pdf),
                subtitle = stringResource(R.string.pdf_meta, pages),
                initial = stringResource(R.string.basket_album_name, month),
                confirm = stringResource(R.string.pdf_make),
                onConfirm = viewModel::buildPdf,
                onDismiss = viewModel::closePdf,
            )
        }
        is PdfStage.Building -> ConfirmSheet(
            title = stringResource(R.string.basket_pdf),
            subtitle = stringResource(R.string.pdf_progress, stage.done, stage.total),
            onDismissRequest = {},
            body = {
                LinearProgressIndicator(
                    progress = { if (stage.total == 0) 0f else stage.done / stage.total.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                )
            },
            actions = {},
        )
        is PdfStage.Ready -> ConfirmSheet(
            title = stringResource(R.string.basket_pdf),
            // 파일 이름만 가운데를 줄이고(확장자·뒤 숫자 보존), 쪽수·용량은 따로 둬서 줄지 않게(§3.5).
            subtitle = stringResource(R.string.pdf_done, stage.pdf.pageCount, PotoqFormat.bytes(stage.pdf.sizeBytes)),
            onDismissRequest = viewModel::closePdf,
            body = {
                Text(
                    stage.pdf.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            },
            actions = {
                SheetPrimaryButton(stringResource(R.string.pdf_save), { viewModel.savePdf(stage.pdf) })
                SheetSecondaryButton(stringResource(R.string.pdf_share), { viewModel.sharePdf(stage.pdf) })
            },
        )
    }
}

private val MediaItem.key: String get() = "${ref.kind}:${ref.id}"

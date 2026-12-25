package app.potoq.feature.similar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OriginalCandidateCard
import app.potoq.core.designsystem.component.PotoqTag
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.SelectionTopBar
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.model.OriginalCandidate
import app.potoq.core.model.SimilarResult
import app.potoq.core.ui.R as UiR
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.ui.grid.fullSpan
import app.potoq.core.ui.grid.mediaCells
import app.potoq.core.ui.grid.mediaHeader
import app.potoq.core.ui.grid.stateOf
import app.potoq.core.ui.grid.toggleAll
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import app.potoq.core.ui.status.AnalysisProgressChip
import app.potoq.core.ui.status.StatusBanner
import app.potoq.core.ui.status.StatusBannerActions
import app.potoq.core.model.MediaRefs
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.math.roundToInt

data class SimilarNav(
    val back: () -> Unit,
    val openViewer: (refs: List<MediaRef>, start: MediaRef) -> Unit,
    val openCompare: (List<MediaRef>) -> Unit,
    val openAnalysisSettings: () -> Unit,
    /** 비교 보기에서 [남긴 사진 선택]으로 돌아온 값(MediaRefs.encode). */
    val compareResults: Flow<String> = emptyFlow(),
)

/**
 * SC-05 비슷한 사진: 뒤로 / 기준 썸네일 + "비슷한 사진" / [선택].
 * (있을 때만) 원본 후보 카드 → "같은 날 · N장" → "다른 날" 날짜 묶음. 부제목·섹션 설명 없음(기준은 썸네일이 보여준다).
 */
@Composable
fun SimilarScreen(basis: SimilarBasis, nav: SimilarNav, viewModel: SimilarViewModel = hiltViewModel()) {
    LaunchedEffect(basis) { viewModel.start(basis) }
    LaunchedEffect(nav.compareResults) { nav.compareResults.collect { viewModel.selectRefs(MediaRefs.decode(it)) } }
    val result by viewModel.result.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val moreOriginals by viewModel.moreOriginals.collectAsStateWithLifecycle()

    HideAppBottomBar(selectionMode)
    BackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    val manageMedia = rememberManageMediaPrompt()
    SelectionEffects(viewModel.selectionActions, onDone = viewModel::clearSelection, onTrashed = {
        viewModel.reload()
        manageMedia.onTrashed()
    })

    val r = result
    val order = remember(r) { r?.let { SimilarViewModel.all(it).map(MediaItem::ref) } ?: emptyList() }
    val open: (MediaItem) -> Unit = { nav.openViewer(order, it.ref) }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            SelectionTopBar(
                countText = PotoqFormat.photos(selection.count),
                sizeText = selection.totalBytes.takeIf { it > 0 }?.let(PotoqFormat::bytes),
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAll,
            )
        } else {
            PotoqTopBar(
                title = stringResource(R.string.similar_title),
                onBack = nav.back,
                titleContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasisThumb(basis)
                        Text(stringResource(R.string.similar_title), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                },
                actions = {
                    if (banner == null) AnalysisProgressChip(status, nav.openAnalysisSettings, compact = true)
                    if (r != null && !r.isEmpty) TextButton(onClick = viewModel::startSelection) { Text(stringResource(R.string.similar_select)) }
                },
            )
        }
        Box(Modifier.weight(1f)) {
            when {
                r == null -> Unit
                !r.available -> Column {
                    val b = banner
                    if (b != null) {
                        StatusBanner(b, StatusBannerActions(onOpen = nav.openAnalysisSettings), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    } else {
                        EmptyState(
                            PotoqIcons.Similar,
                            stringResource(R.string.similar_not_ready),
                            actionLabel = stringResource(R.string.similar_analyze_now),
                            onAction = viewModel::analyzeNow,
                            extra = { if (banner == null) AnalysisProgressChip(status, nav.openAnalysisSettings) },
                        )
                    }
                }
                r.isEmpty -> EmptyState(PotoqIcons.Similar, stringResource(R.string.similar_none))
                else -> ResultGrid(r, viewModel, selectionMode, selection, moreOriginals, open)
            }
        }
        if (selectionMode) {
            val n = selection.count
            val refs = selection.refs.toList()
            val sa = viewModel.selectionActions
            SelectionActionBar(
                actions = listOf(
                    BarAction(stringResource(UiR.string.sel_compare), PotoqIcons.Compare, { nav.openCompare(refs) }, enabled = n in 2..4),
                    BarAction(stringResource(UiR.string.sel_basket), PotoqIcons.Basket, { sa.addToBasket(refs) }, enabled = n > 0),
                    BarAction(stringResource(UiR.string.sel_add_album), PotoqIcons.AddToAlbum, { sa.pickAlbum(refs) }, enabled = n > 0),
                    BarAction(stringResource(UiR.string.sel_delete), PotoqIcons.Delete, { sa.delete(refs) }, enabled = n > 0),
                ),
                overflow = listOf(
                    MenuAction(stringResource(UiR.string.sel_share), { sa.share(refs) }, PotoqIcons.Share, enabled = n > 0),
                    MenuAction(stringResource(UiR.string.sel_favorite), { sa.favorite(refs) }, PotoqIcons.FavoriteBorder, enabled = n > 0),
                    MenuAction(stringResource(UiR.string.sel_share_no_location), { sa.share(refs, stripLocation = true) }, PotoqIcons.LocationOff, enabled = n > 0),
                ),
            )
        }
    }
}

@Composable
private fun ResultGrid(
    r: SimilarResult,
    viewModel: SimilarViewModel,
    selectionMode: Boolean,
    selection: MediaSelection,
    moreOriginals: Boolean,
    open: (MediaItem) -> Unit,
) {
    val sameDay = stringResource(R.string.similar_same_day)
    val otherDays = stringResource(R.string.similar_other_days)
    val moreLabel = stringResource(R.string.similar_more_originals, PotoqFormat.photos((r.originals.size - 1).coerceAtLeast(0)))
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        r.originals.firstOrNull()?.let { first ->
            fullSpan("orig") { OriginalCard(first, open, viewModel::addToBasket, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) }
            val rest = r.originals.drop(1)
            if (rest.isNotEmpty()) {
                fullSpan("orig_more") {
                    TextButton(onClick = viewModel::toggleMoreOriginals, modifier = Modifier.padding(horizontal = 8.dp)) { Text(moreLabel) }
                }
                if (moreOriginals) {
                    rest.forEach { c ->
                        fullSpan("orig_${c.item.ref.id}") { OriginalCard(c, open, viewModel::addToBasket, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                    }
                }
            }
        }
        if (r.sameDay.isNotEmpty()) {
            val items = r.sameDay.map { it.item }
            mediaHeader("same", sameDay, PotoqFormat.photos(items.size), selection.stateOf(items.map { it.ref })) {
                viewModel.setSelection(selection.toggleAll(items))
            }
            mediaCells(items, "s", selection, selectionMode, open, viewModel::setSelection)
        }
        if (r.otherDays.isNotEmpty()) {
            fullSpan("other_h") { SectionHeader(otherDays) }
            r.otherDays.forEach { g ->
                val items = g.hits.map { it.item }
                val (lead, rest) = PotoqFormat.dayHeaderWithCount(g.dayKey, items.size)
                mediaHeader("d${g.dayKey}", lead, rest, selection.stateOf(items.map { it.ref })) {
                    viewModel.setSelection(selection.toggleAll(items))
                }
                mediaCells(items, "o", selection, selectionMode, open, viewModel::setSelection)
            }
        }
    }
}

/** 원본 후보 카드: "원본 · 6배 큼" / "4032×3024 · 3.2MB" / "카메라 · 12월 24일". */
@Composable
private fun OriginalCard(c: OriginalCandidate, open: (MediaItem) -> Unit, addToBasket: (MediaRef) -> Unit, modifier: Modifier) {
    val item = c.item
    val times = c.pixelRatio.roundToInt()
    val sizeTimes = c.sizeRatio.roundToInt()
    val title = when {
        times >= 2 -> stringResource(R.string.original_times, times)
        sizeTimes >= 2 -> stringResource(R.string.original_size, sizeTimes)
        else -> stringResource(R.string.original_plain)
    }
    OriginalCandidateCard(
        title = title,
        line1 = "${PotoqFormat.resolution(item.width, item.height)} · ${PotoqFormat.bytes(item.sizeBytes)}",
        line2 = "${stringResource(item.source.label)} · ${PotoqFormat.date(item.takenAt)}",
        onOpen = { open(item) },
        onAddToBasket = { addToBasket(item.ref) },
        modifier = modifier,
    ) { MediaThumbnail(item.ref, sizePx = MediaImages.LARGE) }
}

private val MediaSource.label: Int
    get() = when (this) {
        MediaSource.CAMERA -> R.string.source_camera
        MediaSource.KAKAO -> R.string.source_kakao
        MediaSource.SCREENSHOT -> R.string.source_screenshot
        MediaSource.DOWNLOAD -> R.string.source_download
        MediaSource.OTHER -> R.string.source_other
    }

/** 기준 썸네일 40dp. 여러 장이면 2장 겹침 + "+8". 밖에서 받은 사진이면 그 이미지 + "받은 사진" 표지. */
@Composable
private fun BasisThumb(basis: SimilarBasis) {
    val shape = MaterialTheme.shapes.small
    when (basis) {
        is SimilarBasis.External -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(40.dp).clip(shape).background(PotoqTheme.colors.photoPlaceholder)) {
                AsyncImage(model = basis.uri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            PotoqTag(stringResource(R.string.similar_received))
        }
        is SimilarBasis.Refs -> {
            val refs = basis.refs
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    if (refs.size > 1) {
                        Box(Modifier.offset(x = 8.dp, y = (-4).dp).size(40.dp).clip(shape).border(2.dp, MaterialTheme.colorScheme.surface, shape)) {
                            MediaThumbnail(refs[1])
                        }
                    }
                    Box(Modifier.size(40.dp).clip(shape).border(2.dp, MaterialTheme.colorScheme.surface, shape).background(PotoqTheme.colors.photoPlaceholder)) {
                        refs.firstOrNull()?.let { MediaThumbnail(it) }
                    }
                }
                if (refs.size > 1) {
                    Text(
                        stringResource(R.string.basis_more, refs.size - 1),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 14.dp),
                    )
                }
            }
        }
    }
}

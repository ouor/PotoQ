package app.potoq.feature.similar

import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.Color
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.PotoqViewerTheme
import app.potoq.core.designsystem.component.PhotoBadge
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.SelectionCircle
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.selection.SelectionEffects
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.time.Instant
import java.time.ZoneId

/** 비교 보기가 돌려주는 결과(남긴 사진) 키. 부르는 화면이 `navigator.results(COMPARE_KEEP)` 로 받는다. */
const val COMPARE_KEEP = "compare.keep"

/**
 * SC-06 비교 보기(검정 배경): [x] "4장 비교" + "확대 같이" 스위치 / 2~4칸(세로 2장 = 위아래, 3~4장 = 2×2, 가로 = 한 줄).
 * 칸 탭 = 남김, 두 번 탭·핀치 = 확대, 끌기 = 이동. 스위치가 켜져 있으면 모든 칸이 같이 움직인다.
 * 하단: 고르기에서 왔으면 [3장 휴지통으로 · 9.4MB], 그 외에는 [남긴 사진 선택] / [닫기]. 부제목·안내 없음.
 *
 * @param onClose 남긴 사진을 돌려주며 닫기(null = 그냥 닫기).
 */
@Composable
fun CompareScreen(args: CompareArgs, onClose: (keep: List<MediaRef>?) -> Unit, viewModel: CompareViewModel = hiltViewModel()) {
    LaunchedEffect(args) { viewModel.start(args) }
    val items by viewModel.items.collectAsStateWithLifecycle()
    val keep by viewModel.keep.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val recommended by viewModel.recommended.collectAsStateWithLifecycle()
    SelectionEffects(viewModel.selectionActions, onDone = {}, onTrashed = { onClose(keep.toList()) })

    val list = items ?: return
    val shared = remember { PaneZoom() }
    val own = remember(list.size) { List(list.size) { PaneZoom() } }
    LaunchedEffect(sync) { if (sync) own.forEach { it.reset() } else shared.reset() }

    PotoqViewerTheme {
        Surface(color = PotoqTheme.colors.viewerBackground, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onClose(null) }, modifier = Modifier.padding(start = 4.dp)) {
                        Icon(PotoqIcons.Close, stringResource(R.string.compare_close))
                    }
                    Text(
                        stringResource(R.string.compare_title, PotoqFormat.photos(list.size)),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    // 사슬 아이콘 토글(9.4). 켜면 primaryContainer 로 채운다.
                    Surface(
                        checked = sync,
                        onCheckedChange = viewModel::setSync,
                        shape = CircleShape,
                        color = if (sync) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        contentColor = if (sync) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(if (sync) Icons.Rounded.Link else Icons.Rounded.LinkOff, null, Modifier.size(20.dp))
                            Text(stringResource(R.string.compare_sync), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Panes(
                    list = list,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                ) { i, item, m ->
                    ComparePane(
                        item = item,
                        kept = item.ref in keep,
                        sharp = item.ref in recommended,
                        zoom = if (sync) shared else own[i],
                        onToggle = { viewModel.toggleKeep(item.ref) },
                        modifier = m,
                    )
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (viewModel.fromPick) {
                        val rest = list.filterNot { it.ref in keep }
                        PotoqBigButton(
                            stringResource(R.string.compare_trash, PotoqFormat.photos(rest.size), PotoqFormat.bytes(rest.sumOf { it.sizeBytes })),
                            viewModel::trashRest,
                            enabled = keep.isNotEmpty() && rest.isNotEmpty(),
                        )
                    } else {
                        PotoqBigButton(stringResource(R.string.compare_select_kept), { onClose(keep.toList()) }, enabled = keep.isNotEmpty())
                        TextButton(onClick = { onClose(null) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.compare_close)) }
                    }
                }
            }
        }
    }
}

/** 칸 배치: 세로 2장 위아래, 3~4장 2×2(3장이면 넷째 칸 비움), 가로는 한 줄. 칸 사이 4dp. */
@Composable
private fun Panes(list: List<MediaItem>, modifier: Modifier, pane: @Composable (Int, MediaItem, Modifier) -> Unit) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val gap = Arrangement.spacedBy(4.dp)
    when {
        landscape -> Row(modifier, horizontalArrangement = gap) {
            list.forEachIndexed { i, item -> pane(i, item, Modifier.weight(1f).fillMaxSize()) }
        }
        list.size <= 2 -> Column(modifier, verticalArrangement = gap) {
            list.forEachIndexed { i, item -> pane(i, item, Modifier.weight(1f).fillMaxSize()) }
        }
        else -> Column(modifier, verticalArrangement = gap) {
            list.chunked(2).forEachIndexed { r, row ->
                Row(Modifier.weight(1f), horizontalArrangement = gap) {
                    row.forEachIndexed { c, item -> pane(r * 2 + c, item, Modifier.weight(1f).fillMaxSize()) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ComparePane(item: MediaItem, kept: Boolean, sharp: Boolean, zoom: PaneZoom, onToggle: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val context = LocalContext.current
    val time = remember(item.takenAt) { timeWithSeconds(item.takenAt) }
    val keepLabel = stringResource(R.string.compare_keep_a11y, time)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val request = remember(item.ref) {
        ImageRequest.Builder(context).data(MediaImages.contentUri(item.ref)).size(1440).build()
    }
    Box(
        modifier
            .clip(shape)
            .background(PotoqTheme.colors.photoPlaceholder)
            .onSizeChanged { size = it }
            .semantics(mergeDescendants = true) {
                contentDescription = keepLabel
                role = Role.Checkbox
                selected = kept
            }
            .pointerInput(zoom) {
                detectTapGestures(onTap = { onToggle() }, onDoubleTap = { zoom.toggle(it, size) })
            }
            .pointerInput(zoom) {
                detectTransformGestures { centroid, pan, gestureZoom, _ -> zoom.transform(centroid, pan, gestureZoom, size) }
            },
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            // 칸 안에 사진 전체(S2-51): 자르면 비교할 가장자리(프레임 양옆)가 안 보인다. 확대는 그대로.
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.offset.x
                translationY = zoom.offset.y
            },
        )
        if (kept) Box(Modifier.fillMaxSize().border(4.dp, MaterialTheme.colorScheme.tertiary, shape))
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            if (kept) {
                Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(PotoqIcons.Check, null, tint = MaterialTheme.colorScheme.onTertiary, modifier = Modifier.size(22.dp))
                }
            } else {
                SelectionCircle(false, size = 32.dp)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (sharp) PhotoBadge(stringResource(app.potoq.core.designsystem.R.string.ds_sharp), PotoqIcons.Sharp)
            PhotoBadge(time, null)
        }
    }
}

/** 칸 확대 상태(1~5배). 같이 확대면 모든 칸이 한 상태를 쓴다. 이동은 칸 밖으로 나가지 않게 막는다. */
@Stable
private class PaneZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    fun transform(centroid: Offset, pan: Offset, zoom: Float, size: IntSize) {
        val next = (scale * zoom).coerceIn(1f, 5f)
        val f = next / scale
        val center = Offset(size.width / 2f, size.height / 2f)
        val o = offset * f + (centroid - center) * (1 - f) + pan
        scale = next
        offset = clamp(o, size)
    }

    fun toggle(tap: Offset, size: IntSize) {
        if (scale > 1.01f) {
            reset()
        } else {
            val center = Offset(size.width / 2f, size.height / 2f)
            scale = 2f
            offset = clamp((center - tap), size)
        }
    }

    private fun clamp(o: Offset, size: IntSize): Offset {
        val mx = (scale - 1) * size.width / 2f
        val my = (scale - 1) * size.height / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
}

/** "오후 12:31:05" — 연속 촬영 구분에 초까지. */
private fun timeWithSeconds(epochMs: Long): String {
    val t = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val ampm = if (t.hour < 12) "오전" else "오후"
    val h = (t.hour % 12).let { if (it == 0) 12 else it }
    return "%s %d:%02d:%02d".format(ampm, h, t.minute, t.second)
}

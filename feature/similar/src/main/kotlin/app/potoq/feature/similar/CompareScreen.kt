package app.potoq.feature.similar

import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.DeleteCheck
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.time.Instant
import java.time.ZoneId

/** 비교 보기가 돌려주는 결과(남긴 사진) 키. 부르는 화면이 `navigator.results(COMPARE_KEEP)` 로 받는다. */
const val COMPARE_KEEP = "compare.keep"

/**
 * SC-06 비교 보기(검정 배경): [x] "4장 비교" + "같이 확대" 토글 / 2~4칸, 찍은 시각 오름차순.
 * 칸 배치는 빈 칸 없는 후보 중 가장 작게 보이는 사진이 가장 큰 것([CompareLayouts], 2B-15). 칸 아래 시각 + 촬영 정보.
 * 칸 탭 = 표지 토글(체크 = 지울 사진), 두 번 탭·핀치 = 확대, 끌기 = 이동. 같이 확대면 모든 칸이 같이 움직이고 위에 배율 알약.
 * 하단: 고르기·검토에서 왔으면 지울 사진 0장 [닫기] / N장 [완료 · N장 지울 사진](표지만 돌려준다, 비활성 없음),
 * 그 외에는 [남긴 사진 선택] / [닫기]. 비교 보기는 어디서 왔든 지우지 않는다(사진 안전, 지우기는 고르기·검토 하단).
 *
 * @param onClose 남긴 사진을 돌려주며 닫기(null = 그냥 닫기).
 */
@Composable
fun CompareScreen(args: CompareArgs, onClose: (keep: List<MediaRef>?) -> Unit, viewModel: CompareViewModel = hiltViewModel()) {
    LaunchedEffect(args) { viewModel.start(args) }
    val items by viewModel.items.collectAsStateWithLifecycle()
    val keep by viewModel.keep.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()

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
                Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Panes(list = list, modifier = Modifier.fillMaxSize()) { i, order, entry, m ->
                        ComparePane(
                            entry = entry,
                            order = order,
                            kept = entry.item.ref in keep,
                            zoom = if (sync) shared else own[i],
                            // 같이 확대가 꺼져 있으면 확대한 칸 안 위쪽에 알약.
                            ownPill = !sync,
                            onToggle = { viewModel.toggleKeep(entry.item.ref) },
                            modifier = m,
                        )
                    }
                    if (sync) ZoomPill(shared.scale, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // 비교 보기는 지우지 않는다: 고르기·검토에서 왔으면 [완료](표지만 돌려준다), 아니면 [남긴 사진 선택].
                    // 회색(비활성) 주 버튼 없음(S2-11).
                    if (viewModel.fromPick) {
                        val toDelete = list.count { it.item.ref !in keep }
                        val label = if (toDelete == 0) {
                            stringResource(R.string.compare_close)
                        } else {
                            stringResource(R.string.compare_done_count, PotoqFormat.photos(toDelete))
                        }
                        PotoqBigButton(label, { onClose(keep.toList()) })
                    } else {
                        PotoqBigButton(stringResource(R.string.compare_select_kept), { onClose(keep.toList()) })
                        TextButton(onClick = { onClose(null) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.compare_close)) }
                    }
                }
            }
        }
    }
}

/**
 * 칸 배치(2B-15): [CompareLayouts] 가 고른 배치대로. 칸 사이 4dp. [pane] 은 (칸 번호, 순번(위 1 + 아래 2 일 때만, 1부터), 칸, 수식어).
 * 칸 번호는 시각 순서의 번호라 확대 상태가 칸을 따라간다.
 */
@Composable
private fun Panes(list: List<CompareEntry>, modifier: Modifier, pane: @Composable (Int, Int?, CompareEntry, Modifier) -> Unit) {
    val density = LocalDensity.current
    val gapDp = 4.dp
    BoxWithConstraints(modifier) {
        val gap = with(density) { gapDp.toPx() }
        // 칸 아래 글줄 한 줄(bodySmall + 위아래 여백). 촬영 정보가 다음 줄로 내려가도 사진 칸이 조금 줄 뿐 겹치지 않는다.
        val caption = with(density) { MaterialTheme.typography.bodySmall.lineHeight.toPx() + 8.dp.toPx() }
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val aspects = list.map { e -> if (e.item.width > 0 && e.item.height > 0) e.item.width.toFloat() / e.item.height else 1f }
        val layout = remember(aspects, w, h, caption) { CompareLayouts.choose(aspects, w, h, gap, caption) }
        val order: (Int) -> Int? = { i -> if (layout.showsOrder) i + 1 else null }
        val slot: @Composable (Int, Modifier) -> Unit = { s, m -> val i = layout.slots[s]; pane(i, order(i), list[i], m) }
        val arrangement = Arrangement.spacedBy(gapDp)
        when (layout.arrangement) {
            CompareArrangement.ROWS -> Column(Modifier.fillMaxSize(), verticalArrangement = arrangement) {
                layout.slots.indices.forEach { slot(it, Modifier.weight(1f).fillMaxWidth()) }
            }
            CompareArrangement.COLUMNS -> Row(Modifier.fillMaxSize(), horizontalArrangement = arrangement) {
                layout.slots.indices.forEach { slot(it, Modifier.weight(1f).fillMaxSize()) }
            }
            CompareArrangement.GRID -> Column(Modifier.fillMaxSize(), verticalArrangement = arrangement) {
                layout.slots.indices.chunked(2).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = arrangement) {
                        row.forEach { slot(it, Modifier.weight(1f).fillMaxSize()) }
                    }
                }
            }
            CompareArrangement.TOP_ONE -> Column(Modifier.fillMaxSize(), verticalArrangement = arrangement) {
                slot(0, Modifier.weight(layout.topFraction).fillMaxWidth())
                Row(Modifier.weight(1f - layout.topFraction).fillMaxWidth(), horizontalArrangement = arrangement) {
                    (1 until layout.slots.size).forEach { slot(it, Modifier.weight(1f).fillMaxSize()) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparePane(entry: CompareEntry, order: Int?, kept: Boolean, zoom: PaneZoom, ownPill: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val item = entry.item
    val shape = RoundedCornerShape(8.dp)
    val context = LocalContext.current
    val time = remember(item.takenAt) { timeWithSeconds(item.takenAt) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val request = remember(item.ref) {
        ImageRequest.Builder(context).data(MediaImages.contentUri(item.ref)).size(1440).build()
    }
    Column(
        modifier.semantics(mergeDescendants = true) {
            // 칸 = 체크 상자(체크 = 지울 사진, 2B-03). 상태 말("지울 사진"/"남길 사진")은 DeleteCheck 가 붙인다.
            contentDescription = time
            role = Role.Checkbox
            selected = !kept
        },
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(shape)
                .background(PotoqTheme.colors.photoPlaceholder)
                .onSizeChanged { size = it }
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
            // 2B-03 표지(10.2 M7·M8): 체크 = 지울 사진 — 사진 70% 불투명 + primary 3dp 테두리 + 왼쪽 위 DeleteCheck 32dp.
            // 남길 사진은 원래 밝기 + 빈 원.
            val dim by androidx.compose.animation.core.animateFloatAsState(if (kept) 0f else 0.3f, androidx.compose.animation.core.tween(120), label = "compareDim")
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            if (!kept) Box(Modifier.fillMaxSize().border(3.dp, MaterialTheme.colorScheme.primary, shape))
            DeleteCheck(!kept, Modifier.align(Alignment.TopStart).padding(8.dp), size = 32.dp)
            if (ownPill) ZoomPill(zoom.scale, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        }
        // 칸 아래: [순번 ·] 시각 + 촬영 정보(2B-15). 좁으면 말줄임 없이 조각 사이에서 다음 줄로(숫자는 줄이지 않는다).
        val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        val dim2 = MaterialTheme.colorScheme.onSurfaceVariant
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (order != null) "$order · $time" else time, style = style, softWrap = false)
            if (entry.shot.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    entry.shot.forEachIndexed { k, part ->
                        Text(if (k == 0) part else "· $part", style = style, color = dim2, softWrap = false)
                    }
                }
            }
        }
    }
}

/** 배율 알약 "200%"(inverseSurface): 배율이 바뀌는 동안과 손을 뗀 뒤 1초. 처음(1배)에는 없다. */
@Composable
private fun ZoomPill(scale: Float, modifier: Modifier = Modifier) {
    val percent = kotlin.math.round(scale * 100).toInt()
    var visible by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(percent) {
        if (first) { first = false; if (percent == 100) return@LaunchedEffect }
        visible = true
        kotlinx.coroutines.delay(1_000)
        visible = false
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
        modifier = modifier,
    ) {
        Text(
            "$percent%",
            color = MaterialTheme.colorScheme.inverseOnSurface,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier
                .testTag(COMPARE_ZOOM_TAG)
                .background(MaterialTheme.colorScheme.inverseSurface, CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** 배율 알약 시험용 태그. */
internal const val COMPARE_ZOOM_TAG = "compare_zoom"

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

package app.potoq.core.ui.grid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 빠른 스크롤(10.2 FastScroller). 평소 6×48dp 핸들(스크롤 중에만, 1.5초 뒤 사라짐),
 * 잡으면 28×52 손잡이 + 왼쪽 월 말풍선. 월이 바뀔 때 진동.
 *
 * 위치는 아이템 인덱스 기준(ADR-0009 r2): 위치 기반 Paging 이라 전체 칸 수가 처음부터 정확하다.
 *
 * @param totalItems 그리드 전체 칸 수(앞에 붙은 칸 포함).
 * @param labelAt 인덱스의 말풍선 글("2023년 9월"). 같은 글이면 같은 구간.
 */
@Composable
fun FastScroller(
    state: LazyGridState,
    totalItems: Int,
    labelAt: (Int) -> String?,
    modifier: Modifier = Modifier,
) {
    if (totalItems <= 0) return
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    val scrolling = state.isScrollInProgress

    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) {
            visible = true
        } else {
            delay(1500)
            visible = false
        }
    }
    val fraction by remember(totalItems) {
        derivedStateOf {
            val info = state.layoutInfo
            val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
            val maxFirst = (totalItems - visibleCount).coerceAtLeast(1)
            (state.firstVisibleItemIndex.toFloat() / maxFirst).coerceIn(0f, 1f)
        }
    }
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxHeight().width(160.dp)) {
        val trackPx = with(density) { (maxHeight - 52.dp).toPx() }.coerceAtLeast(1f)
        AnimatedVisibility(visible || dragging, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopEnd)) {
            Row(
                // 위치는 배치 단계에서만 읽는다: 컴포지션에서 읽으면 플링 중 줄이 바뀔 때마다 이 서브컴포지션 전체가 다시 그려진다.
                Modifier.offset { IntOffset(0, ((if (dragging) dragFraction else fraction) * trackPx).roundToInt()) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dragging) {
                    val index = (dragFraction * (totalItems - 1)).roundToInt()
                    labelAt(index)?.let { label ->
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                        }
                    }
                }
                var lastLabel by remember { mutableStateOf<String?>(null) }
                Box(
                    Modifier
                        .size(width = 36.dp, height = 52.dp)
                        .pointerInput(totalItems) {
                            detectVerticalDragGestures(
                                onDragStart = { dragFraction = fraction; dragging = true },
                                onDragEnd = { dragging = false },
                                onDragCancel = { dragging = false },
                            ) { change, dy ->
                                change.consume()
                                dragFraction = (dragFraction + dy / trackPx).coerceIn(0f, 1f)
                                val index = (dragFraction * (totalItems - 1)).roundToInt()
                                val label = labelAt(index)
                                if (label != null && label != lastLabel) {
                                    if (lastLabel != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    lastLabel = label
                                }
                                scope.launch { state.scrollToItem(index) }
                            }
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (dragging) {
                        Box(Modifier.size(width = 28.dp, height = 52.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)))
                    } else {
                        Box(
                            Modifier.padding(end = 4.dp).size(width = 6.dp, height = 48.dp)
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.8f), CircleShape),
                        )
                    }
                }
            }
        }
    }
}

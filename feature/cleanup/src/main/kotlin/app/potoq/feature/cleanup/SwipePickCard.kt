package app.potoq.feature.cleanup

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.icon.PotoqIcons
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 한 장씩 고르기 카드. 위로 밀면 남기기, 아래로 밀면 정리 후보.
 * 높이의 25% 를 넘기면 결정(넘는 순간 햅틱 한 번), 아니면 제자리로. 끄는 방향의 표지(↑ / ↓)가 진해진다.
 */
@Composable
fun SwipePickCard(onDecide: (keep: Boolean) -> Unit, modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var height by remember { mutableIntStateOf(1) }
    val decide by rememberUpdatedState(onDecide)
    val threshold = height * 0.25f
    val shape = RoundedCornerShape(16.dp)
    var armed by remember { mutableIntStateOf(0) } // -1 위, 1 아래, 0 없음

    Box(
        modifier
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dy ->
                        change.consume()
                        scope.launch { offset.snapTo(offset.value + dy) }
                        val now = when {
                            offset.value < -threshold -> -1
                            offset.value > threshold -> 1
                            else -> 0
                        }
                        if (now != 0 && now != armed) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        armed = now
                    },
                    onDragEnd = {
                        val v = offset.value
                        scope.launch {
                            if (abs(v) > threshold) {
                                offset.animateTo(if (v < 0) -height * 1.2f else height * 1.2f)
                                decide(v < 0)
                                offset.snapTo(0f)
                            } else {
                                offset.animateTo(0f)
                            }
                            armed = 0
                        }
                    },
                    onDragCancel = {
                        scope.launch { offset.animateTo(0f) }
                        armed = 0
                    },
                )
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = offset.value
                    rotationZ = offset.value / height * 4f
                    alpha = 1f - (abs(offset.value) / height).coerceIn(0f, 0.6f)
                }
                .clip(shape)
                .background(PotoqTheme.colors.photoPlaceholder),
        ) {
            content()
            if (armed != 0) {
                val keep = armed < 0
                Box(
                    Modifier
                        .align(if (keep) Alignment.TopCenter else Alignment.BottomCenter)
                        .padding(24.dp)
                        .size(64.dp)
                        .background(if (keep) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (keep) PotoqIcons.Keep else PotoqIcons.Discard,
                        null,
                        tint = if (keep) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

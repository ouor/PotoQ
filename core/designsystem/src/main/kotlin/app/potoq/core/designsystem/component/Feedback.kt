package app.potoq.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface
import app.potoq.core.designsystem.theme.PotoqMotion
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 빈 상태(10.4): 72dp 원 안 36dp 아이콘 / 짧은 명사형 제목 / 행동 버튼(선택). 설명 문장 없음.
 * [extra] 는 결과 없음 화면의 분석 칩처럼 버튼 아래 붙는 요소.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    extra: (@Composable () -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(vertical = 32.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (actionLabel != null) {
                Spacer(Modifier.height(24.dp))
                Button(onClick = onAction, modifier = Modifier.height(48.dp)) { Text(actionLabel) }
            }
            if (extra != null) {
                Spacer(Modifier.height(16.dp))
                extra()
            }
        }
    }
}

/** 스낵바 자리(10.4). M3 Snackbar(inverseSurface) 그대로. */
@Composable
fun PotoqSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data ->
        Snackbar(data, shape = MaterialTheme.shapes.extraSmall, actionColor = MaterialTheme.colorScheme.inversePrimary)
    }
}

/**
 * 되돌리기 스낵바: 결과 명사형 문구 + "되돌리기", 10초 고정. 눌렀으면 true.
 * 문구 예: "15장 휴지통으로 옮김".
 */
suspend fun SnackbarHostState.showUndo(message: String, actionLabel: String): Boolean {
    val result = withTimeoutOrNull(10_000) {
        showSnackbar(message, actionLabel = actionLabel, duration = SnackbarDuration.Indefinite)
    }
    return result == SnackbarResult.ActionPerformed
}

/** 동작이 있는 짧은 스낵바(예: "카카오톡으로 7장 보냄 [바구니 비우기]"). 10초. */
suspend fun SnackbarHostState.showWithAction(message: String, actionLabel: String): Boolean = showUndo(message, actionLabel)

/**
 * 작은 바구니 막대(cycle 2, S2-25): 썸네일 겹침(최대 3장, 32dp) + 숫자만. 글은 TalkBack 만([label] "바구니 7장").
 * inverseSurface, 모서리 16, 높이 48. 담길 때 숫자가 바뀌며 살짝 튀어 오름(150ms).
 */
@Composable
fun BasketBar(
    label: String,
    count: Int,
    thumbnailCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: @Composable (index: Int) -> Unit,
) {
    val bump = remember { Animatable(1f) }
    LaunchedEffect(count) {
        bump.snapTo(1f)
        bump.animateTo(1.06f, tween(PotoqMotion.SHORT / 2))
        bump.animateTo(1f, tween(PotoqMotion.SHORT))
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
        modifier = modifier.scale(bump.value).clearAndSetSemantics { contentDescription = label; role = Role.Button },
    ) {
        Row(
            Modifier.height(48.dp).padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val n = thumbnailCount.coerceAtMost(3)
            Box(Modifier.width((32 + (n - 1).coerceAtLeast(0) * 20).dp)) {
                repeat(n) { i ->
                    Box(
                        Modifier
                            .offset(x = (i * 20).dp)
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(2.dp, MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(8.dp)),
                    ) { thumbnail(i) }
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(String.format(java.util.Locale.ROOT, "%,d", count), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
    }
}

@PotoqPreviews
@Composable
private fun FeedbackPreview() = PreviewSurface {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.height(260.dp)) { EmptyState(PotoqIcons.NoPermission, "사진 접근 권한 없음", actionLabel = "사진 접근 허용") }
        BasketBar("바구니 7장", 7, 3, {}) { SyntheticPhoto(it.toLong()) }
    }
}

package app.potoq.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/**
 * 확인 시트(10.6): 제목 / (선택) 부제목·본문 / 세로로 쌓은 큰 버튼. 안전한 선택이 Filled.
 * 설명 줄 대신 제목과 버튼 이름에 숫자를 담는다.
 */
@Composable
fun ConfirmSheet(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    body: @Composable ColumnScope.() -> Unit = {},
    actions: @Composable ColumnScope.() -> Unit,
) {
    PotoqSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            body()
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

/**
 * 아래 시트(ModalBottomSheet 대신). 대화상자처럼 페이드로 나타나고 사라진다: 창 애니메이션
 * (테마 windowAnimationStyle, [app.potoq.core.designsystem.theme.PotoqTransitions.DIALOG_FADE_MS])이 바탕막과 시트를 함께 흐리게 한다.
 * 닫기: 바탕막 누르기 · 뒤로 · 시트를 아래로 끌기(화면 높이의 [DISMISS_FRACTION] 넘게, 또는 빠르게). 끌다 놓으면 제자리로.
 * 안쪽 목록이 스크롤을 먹으면 그 위에서는 끌어 닫지 않는다(손잡이·제목 쪽에서 끈다).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PotoqSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val scope = rememberCoroutineScope()
            val drag = remember { Animatable(0f) }
            val dismissPx = with(density) { (maxHeight * DISMISS_FRACTION).toPx() }
            val flingPx = with(density) { DISMISS_VELOCITY.toPx() }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { currentOnDismiss() },
            )
            Surface(
                color = containerColor,
                shape = BottomSheetDefaults.ExpandedShape,
                modifier = modifier
                    .align(Alignment.BottomCenter)
                    .statusBarsPadding()
                    .padding(top = 24.dp)
                    .widthIn(max = BottomSheetDefaults.SheetMaxWidth)
                    .fillMaxWidth()
                    .imePadding()
                    .offset { IntOffset(0, drag.value.roundToInt()) }
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta -> scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) } },
                        onDragStopped = { velocity ->
                            if (drag.value > dismissPx || velocity > flingPx) currentOnDismiss() else drag.animateTo(0f)
                        },
                    )
                    // 시트 안을 눌러도 바탕막 누르기로 닫히지 않게.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(Modifier.fillMaxWidth()) {
                    SheetHandle()
                    content()
                }
            }
        }
    }
}

/** 시트 위 손잡이(32×4dp). */
@Composable
private fun SheetHandle() {
    Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
    }
}

/** 화면 높이 대비 이만큼 끌면 닫힌다. */
internal const val DISMISS_FRACTION = 0.25f
private val DISMISS_VELOCITY = 1200.dp // 초당

/** 시트 안 주 버튼(Filled 56dp). */
@Composable
fun SheetPrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) = PotoqBigButton(text, onClick, enabled = enabled)

/** 시트 안 보조 버튼(Outlined 56dp). */
@Composable
fun SheetSecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

/** 시트 안 Text 버튼. */
@Composable
fun SheetTextButton(text: String, onClick: () -> Unit, danger: Boolean = false) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}

/**
 * 확인 대화상자(10.6): 영구 삭제·분석 결과 지우기·분석 파일 다시 받기만.
 * [destructive] 면 확인 버튼이 error 색.
 */
@Composable
fun ConfirmDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
    icon: ImageVector? = PotoqIcons.DeleteForever,
    destructive: Boolean = true,
    dismissLabel: String = stringResource(R.string.ds_cancel),
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = icon?.let { { Icon(it, null, tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary) } },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = text?.let { { Text(it, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

@PotoqPreviews
@Composable
private fun DialogPreview() = PreviewSurface {
    ConfirmDialog("12장을 영구 삭제할까요?", "영구 삭제", {}, {}, text = "되돌릴 수 없어요.")
}

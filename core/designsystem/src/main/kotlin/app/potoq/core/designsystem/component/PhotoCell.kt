package app.potoq.core.designsystem.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface
import app.potoq.core.designsystem.theme.PotoqMotion

/** 고르기 표지(10.2): 후보(빈 원) / 남김(테두리 + 체크). */
enum class PickMark { NONE, CANDIDATE, KEPT }

/**
 * 사진 칸 겹침 요소(PhotoCell 10.2). 이미지는 [image] 슬롯이 그린다(`:core:ui` 의 썸네일 로더).
 * 사진 위에는 기본적으로 아무것도 얹지 않는다 — 동영상 길이·모션 포토만 사진 탭에서 보이고,
 * 즐겨찾기·보냄은 호출 쪽이 화면에 따라 켠다(4.3 원칙 2).
 *
 * 사진 탭 그리드에서 수천 칸이 그려지므로 겹침 요소는 조건부로만 구성한다.
 */
@Immutable
data class PhotoCellState(
    val selectionMode: Boolean = false,
    val selected: Boolean = false,
    val durationText: String? = null,
    val motion: Boolean = false,
    val favorite: Boolean = false,
    val sent: Boolean = false,
    val pick: PickMark = PickMark.NONE,
    val sharp: Boolean = false,
)

@Composable
fun PhotoCellFrame(
    state: PhotoCellState,
    modifier: Modifier = Modifier,
    /** false 면 바탕(photoPlaceholder)을 칸이 칠하지 않는다: 이미지가 불러오는 동안만 스스로 칠할 때(그리드). */
    placeholder: Boolean = true,
    image: @Composable BoxScope.() -> Unit,
) {
    // 그리드에서 한 화면 50칸 넘게 그려진다. 선택 모드가 아니면 애니메이션·자르기 층·투명 배경을 만들지 않는다
    // (칸마다 RenderNode·Animatable 이 생기면 120 Hz 플링에서 프레임 예산을 넘는다).
    val inset = if (state.selectionMode) {
        animateDpAsState(
            targetValue = if (state.selected) 10.dp else 0.dp,
            animationSpec = tween(PotoqMotion.SHORT, easing = PotoqMotion.Standard),
            label = "cellInset",
        ).value
    } else {
        0.dp
    }
    val kept = state.pick == PickMark.KEPT
    val outer = modifier.aspectRatio(1f)
    Box(if (state.selected) outer.background(MaterialTheme.colorScheme.secondaryContainer) else outer) {
        val inner = Modifier.fillMaxSize()
        val shaped = if (inset > 0.dp) inner.padding(inset).clip(RoundedCornerShape(12.dp)) else inner
        Box(if (placeholder) shaped.background(PotoqTheme.colors.photoPlaceholder) else shaped, content = image)
        if (kept) {
            Box(Modifier.fillMaxSize().border(4.dp, MaterialTheme.colorScheme.tertiary))
        }
        val anyBadge = state.durationText != null || state.motion || state.favorite || state.sent || state.sharp
        if (anyBadge) ClampFontScale(1.3f) {
            if (state.durationText != null || state.motion) {
                Row(Modifier.align(Alignment.TopEnd).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.motion) {
                        Icon(PotoqIcons.MotionPhoto, null, tint = PotoqTheme.colors.onPhoto, modifier = Modifier.size(16.dp))
                    }
                    if (state.durationText != null) {
                        Text(state.durationText, style = photoLabelStyle(), color = PotoqTheme.colors.onPhoto)
                    }
                }
            }
            if (state.favorite) {
                Icon(
                    PotoqIcons.Favorite,
                    contentDescription = null,
                    tint = PotoqTheme.colors.onPhoto,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(16.dp),
                )
            }
            if (state.sent) {
                // 표지 M5: 글자 없이 send 16dp. 글은 TalkBack 만(9.4).
                Icon(
                    PotoqIcons.Sent,
                    contentDescription = stringResource(R.string.ds_sent),
                    tint = PotoqTheme.colors.onPhoto,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(16.dp),
                )
            }
            if (state.sharp) {
                PhotoBadge(stringResource(R.string.ds_sharp), PotoqIcons.Sharp, Modifier.align(Alignment.BottomStart).padding(6.dp))
            }
        }
        if (state.selectionMode) {
            SelectionCircle(state.selected, Modifier.align(Alignment.TopStart).padding(4.dp))
        }
        when (state.pick) {
            PickMark.NONE -> Unit
            PickMark.CANDIDATE -> Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp)
                    .border(2.dp, PotoqTheme.colors.onPhoto, CircleShape)
                    .background(PotoqTheme.colors.selectionScrim, CircleShape),
            )
            PickMark.KEPT -> CheckCircle(
                MaterialTheme.colorScheme.tertiary,
                MaterialTheme.colorScheme.onTertiary,
                28.dp,
                Modifier.align(Alignment.TopEnd).padding(6.dp),
            )
        }
    }
}

/** 선택 원 24dp: 미선택 = 흰 테두리 빈 원, 선택 = primary 원 + 체크. */
@Composable
fun SelectionCircle(selected: Boolean, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 24.dp) {
    if (selected) {
        CheckCircle(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, size, modifier)
    } else {
        Box(
            modifier.size(size)
                .background(PotoqTheme.colors.selectionScrim, CircleShape)
                .border(2.dp, PotoqTheme.colors.onPhoto, CircleShape),
        )
    }
}

@Composable
private fun CheckCircle(bg: Color, fg: Color, size: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    Box(
        modifier.size(size).background(bg, CircleShape).border(2.dp, PotoqTheme.colors.onPhoto, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(PotoqIcons.Check, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.7f))
    }
}

/** 사진 위 작은 알약 표지(보냄, 선명). photoBadge 바탕. */
@Composable
fun PhotoBadge(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(PotoqTheme.colors.photoBadge, CircleShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = PotoqTheme.colors.onPhoto, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = PotoqTheme.colors.onPhoto)
    }
}

@Composable
private fun photoLabelStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(
    shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 8f),
)

/** 썸네일 디코딩 실패 칸(SC-01): broken_image 아이콘. */
@Composable
fun BrokenPhoto(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(PotoqIcons.BrokenImage, stringResource(R.string.ds_cannot_open), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 프리뷰·디버그용 합성 사진(하늘·땅·흐린 원). 실제 사진 대신. */
@Composable
fun SyntheticPhoto(seed: Long, modifier: Modifier = Modifier) {
    val hue = (seed * 47 % 360).toFloat()
    val sky = Color.hsv(hue, 0.25f, 0.92f)
    val ground = Color.hsv((hue + 90) % 360, 0.35f, 0.55f)
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(0f to sky, 0.55f to sky, 0.6f to ground, 1f to ground))) {
        Box(
            Modifier.align(Alignment.Center).size(28.dp)
                .background(Brush.radialGradient(listOf(Color.hsv((hue + 180) % 360, 0.5f, 0.95f), Color.Transparent)), CircleShape),
        )
    }
}

@PotoqPreviews
@Composable
private fun PhotoCellPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(8.dp)) {
        val states = listOf(
            PhotoCellState(),
            PhotoCellState(durationText = "1:15"),
            PhotoCellState(selectionMode = true),
            PhotoCellState(selectionMode = true, selected = true),
            PhotoCellState(sent = true),
            PhotoCellState(pick = PickMark.CANDIDATE, sharp = true),
            PhotoCellState(pick = PickMark.KEPT),
            PhotoCellState(favorite = true, motion = true),
        )
        states.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEachIndexed { c, s ->
                    PhotoCellFrame(s, Modifier.width(96.dp)) { SyntheticPhoto((r * 4 + c).toLong()) }
                }
            }
        }
    }
}

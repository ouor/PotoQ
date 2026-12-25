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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface
import app.potoq.core.designsystem.theme.PotoqMotion

/**
 * 고르기·검토·비교 표지(10.2 M7·M8, KeepMark/TrashMark): 남길 사진 / 지울 사진 두 상태뿐("아직 안 고름" 없음).
 * [NONE] = 고르기 밖.
 */
enum class PickMark {
    NONE,
    KEEP,
    TRASH,

    /** cycle 1 이름: 고르기에서 남기지 않은 사진 = 지울 사진. [TRASH] 로 그린다. */
    @Deprecated("cycle 2: TRASH", ReplaceWith("PickMark.TRASH"))
    CANDIDATE,

    /** cycle 1 이름. [KEEP] 으로 그린다. */
    @Deprecated("cycle 2: KEEP", ReplaceWith("PickMark.KEEP"))
    KEPT,
}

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
    /** cycle 2 에서 없앤 "◎ 선명" 알약(10.2): 그리지 않는다. 추천 1장은 첫 칸 + 미리 체크로 드러난다. */
    @Deprecated("10.2: 선명 표지 없음")
    val sharp: Boolean = false,
    /** M4 내 앨범에 있음(정리 검토·고르기만): 왼쪽 아래 photo_album 18dp. 즐겨찾기와 같이 나오지 않는다. */
    val inAlbum: Boolean = false,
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
    @Suppress("DEPRECATION")
    val pick = when (state.pick) {
        PickMark.CANDIDATE -> PickMark.TRASH
        PickMark.KEPT -> PickMark.KEEP
        else -> state.pick
    }
    val outer = modifier.aspectRatio(1f)
    Box(if (state.selected) outer.background(MaterialTheme.colorScheme.secondaryContainer) else outer) {
        val inner = Modifier.fillMaxSize()
        val shaped = if (inset > 0.dp) inner.padding(inset).clip(RoundedCornerShape(12.dp)) else inner
        Box(if (placeholder) shaped.background(PotoqTheme.colors.photoPlaceholder) else shaped, content = image)
        if (pick != PickMark.NONE) {
            // 지울 사진: 사진 42% 만 보이게(검정 58%), 남길 사진: 칸 안쪽 3dp primary 테두리. 바뀔 때 120ms.
            val dim by animateFloatAsState(if (pick == PickMark.TRASH) 0.58f else 0f, tween(120), label = "pickDim")
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            if (pick == PickMark.KEEP) Box(Modifier.fillMaxSize().border(3.dp, MaterialTheme.colorScheme.primary))
        }
        // 한 모서리에 표지 하나: 고르기 표지가 오른쪽 위를 쓰면 동영상·모션 표지는 그리지 않는다.
        val showPlay = pick == PickMark.NONE && (state.durationText != null || state.motion)
        val anyBadge = showPlay || state.favorite || state.sent || state.inAlbum
        if (anyBadge) ClampFontScale(1.3f) {
            if (showPlay) {
                Row(Modifier.align(Alignment.TopEnd).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.motion) {
                        Icon(PotoqIcons.Play, null, tint = PotoqTheme.colors.onPhoto, modifier = Modifier.size(16.dp)) // M2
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
            if (state.inAlbum && !state.favorite) {
                Icon(
                    PotoqIcons.TabAlbumsSelected,
                    contentDescription = stringResource(R.string.ds_in_album),
                    tint = PotoqTheme.colors.onPhoto,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(18.dp),
                )
            }
        }
        if (state.selectionMode) {
            SelectionCircle(state.selected, Modifier.align(Alignment.TopStart).padding(4.dp))
        }
        when (pick) {
            PickMark.KEEP -> KeepMark(Modifier.align(Alignment.TopEnd).padding(6.dp))
            PickMark.TRASH -> TrashMark(Modifier.align(Alignment.TopEnd).padding(6.dp))
            else -> Unit
        }
    }
}

/** M7 남길 사진: primary 원 + 체크(흰 2dp 테두리). 칸 테두리는 [PhotoCellFrame] 이 그린다. */
@Composable
fun KeepMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 28.dp) {
    val label = stringResource(R.string.ds_keep_mark)
    CheckCircle(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, size, modifier.semantics { contentDescription = label })
}

/** M8 지울 사진: 검정 55% 원 + delete 18dp(28dp 기준). 사진 흐림은 [PhotoCellFrame] 이 그린다. */
@Composable
fun TrashMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 28.dp) {
    Box(modifier.size(size).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(PotoqIcons.Delete, contentDescription = stringResource(R.string.ds_trash_mark), tint = Color.White, modifier = Modifier.size(size * 0.64f))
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
            PhotoCellState(pick = PickMark.TRASH),
            PhotoCellState(pick = PickMark.KEEP, inAlbum = true),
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

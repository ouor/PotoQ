package app.potoq.core.ui.image

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.potoq.core.designsystem.component.BrokenPhoto
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade

/**
 * 사진 이미지 요청 모델(ADR-0009 r2).
 * - 그리드·목록 썸네일: Coil 데이터 = [MediaRef]. `:core:media` 의 `loadThumbnail` Fetcher 가 받는다(디버그 가짜 모드는 합성 이미지).
 * - 뷰어 원본: Coil 데이터 = [contentUri] (Coil 기본 경로, telephoto 서브샘플링).
 */
object MediaImages {
    /** 썸네일 크기 버킷(px): 4열 이상 256, 3열·큰 칸 512. */
    const val SMALL = 256
    const val LARGE = 512

    fun contentUri(ref: MediaRef): Uri = ContentUris.withAppendedId(
        when (ref.kind) {
            MediaKind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            MediaKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        },
        ref.id,
    )

    /** 썸네일 메모리 캐시 키. `:core:media` ThumbnailKeyer 와 같은 규칙("t:id:bucket") — 뷰어 자리 그림에 쓴다. */
    fun thumbnailKey(ref: MediaRef, bucket: Int = LARGE): String = "t:${ref.id}:$bucket"
}

/**
 * 썸네일 한 장. 불러오는 동안 바탕(photoPlaceholder, 깜빡임 없음)은 칸이 그린다. 실패하면 broken_image.
 * 그리드에서 수천 번 호출되므로 요청 객체를 기억하고 crossfade 는 끈다.
 */
@Composable
fun MediaThumbnail(
    ref: MediaRef,
    modifier: Modifier = Modifier,
    sizePx: Int = MediaImages.SMALL,
    contentDescription: String? = null,
    /** 불러오는 동안만 칠할 바탕. 다 불러오면 칠하지 않는다(사진 밑에 한 겹 더 칠하지 않게). */
    placeholder: Color? = null,
    /** 그리드 칸은 Crop(기본). 뷰어의 동영상 미리 보기처럼 원본 비율로 보일 곳은 Fit. */
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val request = remember(ref, sizePx) {
        ImageRequest.Builder(context)
            .data(ref)
            .size(sizePx)
            .crossfade(false)
            .build()
    }
    var failed by remember(ref) { mutableStateOf(false) }
    var loaded by remember(ref, sizePx) { mutableStateOf(false) }
    if (failed) {
        BrokenPhoto(modifier)
    } else {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            // loaded 는 그리기 단계에서만 읽는다(불러오기가 끝나도 다시 컴포즈하지 않는다).
            modifier = (if (placeholder != null) modifier.drawBehind { if (!loaded) drawRect(placeholder) } else modifier).fillMaxSize(),
            onState = {
                if (it is AsyncImagePainter.State.Error) failed = true
                loaded = it is AsyncImagePainter.State.Success
            },
        )
    }
}

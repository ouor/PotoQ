package app.potoq.image

import android.content.Context
import app.potoq.core.media.thumb.MediaThumbnails
import coil3.ImageLoader
import coil3.request.crossfade

/**
 * 앱 전체 Coil 이미지 로더(ADR-0009 r2). 기본 설정은 코어 B의 [MediaThumbnails.newImageLoader]
 * (MediaRef 썸네일 Fetcher·Keyer, 메모리 캐시 25%, 그리드 전용 스레드, 네트워크 없음).
 * 디버그 빌드는 가짜 데이터일 때 합성 이미지 인터셉터를 더한다(실제 사진이 화면에 나오지 않게).
 * 썸네일 Fetcher·Keyer 는 newImageLoader 가 같은 등록부에 넣는다(로더는 한 번만 만든다).
 */
object PotoqImageLoader {
    fun build(context: Context): ImageLoader = MediaThumbnails.newImageLoader(
        context,
        components = { VariantImages.install(this, context) },
    ) {
        crossfade(false)
    }
}

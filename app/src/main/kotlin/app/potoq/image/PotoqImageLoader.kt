package app.potoq.image

import android.content.Context
import app.potoq.core.media.thumb.MediaThumbnails
import coil3.ImageLoader
import coil3.request.crossfade

/**
 * 앱 전체 Coil 이미지 로더(ADR-0009 r2). 기본 설정은 코어 B의 [MediaThumbnails.newImageLoader]
 * (MediaRef 썸네일 Fetcher·Keyer, 메모리 캐시 25%, 그리드 전용 스레드, 네트워크 없음).
 * 디버그 빌드는 가짜 데이터일 때 합성 이미지 인터셉터를 더한다(실제 사진이 화면에 나오지 않게).
 *
 * Coil 의 `components {}` 는 레지스트리를 통째로 바꾸므로, 썸네일 구성 요소와 변형별 구성 요소를 한 블록에서 등록한다.
 */
object PotoqImageLoader {
    fun build(context: Context): ImageLoader = MediaThumbnails.newImageLoader(context) {
        crossfade(false)
        components {
            add(app.potoq.core.media.thumb.ThumbnailFetcher.Factory(context.contentResolver))
            add(app.potoq.core.media.thumb.ThumbnailKeyer())
            VariantImages.install(this, context)
        }
    }
}

package app.potoq.core.media.thumb

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MediaThumbnailsKeyTest {
    @Test fun idOfThumbnailAndViewerKeys() {
        assertThat(MediaThumbnails.idOfKey("t:1000055745:256")).isEqualTo(1000055745L)
        assertThat(MediaThumbnails.idOfKey("content://media/external/images/media/42")).isEqualTo(42L)
        assertThat(MediaThumbnails.idOfKey("content://media/external/video/media/7?x=1")).isEqualTo(7L)
        assertThat(MediaThumbnails.idOfKey("https://example.com/1")).isNull()
        assertThat(MediaThumbnails.idOfKey("fake:3")).isNull()
    }
}

package app.potoq.feature.viewer.realmedia

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.potoq.core.media.thumb.ForeignImageFetcher
import app.potoq.core.media.thumb.MediaThumbnails
import app.potoq.core.media.thumb.ThumbnailFetcher
import app.potoq.core.model.ForeignImage
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.feature.viewer.TestForeignProvider
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * 앱 설정 Coil 로더([MediaThumbnails.newImageLoader] + `:app` 처럼 덧붙인 구성요소)로 실제 파일을 디코딩한다.
 * MediaStore 는 건드리지 않는다: MediaRef 는 Fetcher *고르기*까지만 보고(fetch 하지 않음), 디코딩은 앱 전용 파일·시험 provider.
 * 0.8.1 회귀(로더를 두 번 만들어 MediaRef Fetcher 를 못 찾음 → 모든 썸네일 깨짐) 방지.
 */
@RunWith(AndroidJUnit4::class)
class ThumbnailLoaderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = Fixtures.context
    private val log = mutableListOf<String>()

    @After fun cleanUp() {
        TestForeignProvider.clear(context.cacheDir)
        Fixtures.log("ThumbnailLoaderTest", log)
    }

    /** `:app` 의 PotoqImageLoader 와 같은 모양: 덧붙인 구성요소(디버그 가짜 이미지 인터셉터 자리) + crossfade 끔. */
    private fun productionLikeLoader(): ImageLoader = MediaThumbnails.newImageLoader(
        context,
        components = { add(Interceptor { chain -> chain.proceed() }) },
    ) { crossfade(false) }

    @Test fun registryRoutesMediaRefAndForeignImageToOurFetchers() {
        val loader = productionLikeLoader()
        val options = Options(context)
        val ref = MediaRef(1L, MediaKind.IMAGE)
        assertSame("nothing may map MediaRef away", ref, loader.components.map(ref, options))
        val thumb = loader.components.newFetcher(ref, options, loader)?.first
        assertTrue("MediaRef fetcher = $thumb", thumb is ThumbnailFetcher) // 만들기만, fetch 하지 않는다(MediaStore 없음)
        val foreign = ForeignImage(TestForeignProvider.uri(TestForeignProvider.GOOD).toString())
        assertTrue(loader.components.newFetcher(loader.components.map(foreign, options), options, loader)?.first is ForeignImageFetcher)
    }

    private fun execute(loader: ImageLoader, data: Any, size: Size): ImageResult = runBlocking {
        loader.execute(ImageRequest.Builder(context).data(data).size(size).build())
    }

    @Test fun fileUriAndForeignContentDecodeThroughTheAppLoader() {
        val loader = productionLikeLoader()
        // 뷰어 원본 경로(Coil 기본 경로): 앱 전용 파일.
        val r = execute(loader, Uri.fromFile(Fixtures.file("photo_land.jpg")), Size(512, 512))
        log += "file -> $r"
        assertTrue("file uri: $r", r is SuccessResult)
        val img = (r as SuccessResult).image
        assertTrue("size ${img.width}x${img.height} over 512", maxOf(img.width, img.height) <= 512)
        assertTrue("aspect ${img.width}x${img.height} != 16:9", abs(img.width * 9 - img.height * 16) <= 16)

        // 다른 앱 파일(한도 있는 ForeignImageFetcher): 시험 provider 의 64×48 JPEG.
        val f = execute(loader, ForeignImage(TestForeignProvider.uri(TestForeignProvider.GOOD).toString()), Size.ORIGINAL)
        log += "foreign -> $f"
        assertTrue("foreign: $f", f is SuccessResult)
        assertEquals(64, (f as SuccessResult).image.width)
        assertEquals(48, f.image.height)
    }

    /** 실제 [MediaThumbnail] 컴포저블: Fit 은 원본 비율 그대로 가운데, Crop 은 칸을 꽉 채우고 가장자리를 자른다(늘이지 않는다). */
    @Test fun mediaThumbnailFitAndCropHaveTheRightGeometry() {
        Fixtures.installLoader()
        val ref = MediaRef(9_001L, MediaKind.IMAGE)
        Fixtures.posters[ref.id] = "photo_land.jpg"
        Fixtures.file("photo_land.jpg")
        var scale by mutableStateOf(ContentScale.Fit)
        val host = FrameHost(200, 200)
        rule.setContent { host.Content { Box(Modifier) { MediaThumbnail(ref, sizePx = MediaImages.LARGE, contentScale = scale) } } }

        fun loaded(label: String): Pixels? {
            var p: Pixels? = null
            rule.waitUntil(10_000) {
                p = host.capture(rule.activity)?.let(Pixels::of)
                p?.bbox { c -> Palette.near(c, Palette.GREEN) } != null
            }
            rule.waitForIdle()
            return host.capture(rule.activity)?.also { Fixtures.savePng(it, "ThumbnailLoaderTest", "thumb-$label") }?.let(Pixels::of)
        }

        val fit = requireNotNull(loaded("fit"))
        val fitBounds = fit.bbox { Palette.any(it, Palette.PHOTO) }
        val want = host.box(16f / 9f)
        log += "fit bounds=$fitBounds want=$want"
        assertTrue("Fit bounds $fitBounds != $want", fitBounds != null && fitBounds.near(want, 3))

        rule.runOnIdle { scale = ContentScale.Crop }
        val crop = requireNotNull(loaded("crop"))
        val cropBounds = crop.bbox { Palette.any(it, Palette.PHOTO) }
        val full = android.graphics.Rect(0, 0, host.width, host.height)
        val red = { c: Int -> Palette.near(c, Palette.RED) }
        val ratio = crop.run(crop.w / 2, crop.h / 2, true, red).toFloat() / crop.run(crop.w / 2, crop.h / 2, false, red)
        log += "crop bounds=$cropBounds circle ratio=$ratio"
        assertTrue("Crop bounds $cropBounds != $full", cropBounds != null && cropBounds.near(full, 1))
        assertTrue("Crop stretched: circle ratio $ratio", ratio in 0.93f..1.07f)
        // 16:9 를 정사각형에 Crop: 좌우가 잘려 왼쪽 위 빨간 표지는 보이지 않는다(늘였다면 보인다).
        assertTrue("Crop kept the TL marker (stretched instead of cropped)", !red(crop[4, 4]))
    }
}

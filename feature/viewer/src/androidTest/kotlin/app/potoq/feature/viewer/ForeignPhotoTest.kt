package app.potoq.feature.viewer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.model.ForeignImage
import app.potoq.core.model.ViewerContext
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * 다른 앱이 연 사진(2B-10, 2B-11)을 시험용 provider([TestForeignProvider], MediaStore 아님)로 연다.
 * 앱의 ImageLoader 는 ForeignImage 를 core:media 의 한도 있는 Fetcher 로 읽는다. 이 모듈 시험에서는
 * ForeignImage → content Uri 로 바꿔 Coil 기본 경로로 읽는다(열기·실패 표시만 본다).
 */
@RunWith(AndroidJUnit4::class)
class ForeignPhotoTest {
    @get:Rule val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val successes = AtomicInteger()
    private val errors = AtomicInteger()

    @Before fun loader() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .components { add(Mapper<ForeignImage, android.net.Uri> { data, _ -> android.net.Uri.parse(data.uri) }) }
                .eventListener(object : EventListener() {
                    override fun onSuccess(request: ImageRequest, result: SuccessResult) { successes.incrementAndGet() }
                    override fun onError(request: ImageRequest, result: ErrorResult) { errors.incrementAndGet() }
                })
                .build(),
        )
    }

    @After fun cleanUp() = TestForeignProvider.clear(context.cacheDir)

    @Test fun validJpegOpensWithNoSheetAndNoBrokenMark() {
        rule.setContent { ForeignPhoto(ViewerContext.Foreign(TestForeignProvider.uri(TestForeignProvider.GOOD).toString(), "image/jpeg"), onTap = {}) }
        rule.waitUntil(10_000) { successes.get() > 0 || errors.get() > 0 }
        rule.waitForIdle()
        assertEquals(0, errors.get())
        rule.onNodeWithTag(BROKEN_PHOTO_TAG).assertDoesNotExist()
        // 2B-10: 기본 갤러리 시트 없음(문구도 버튼도 없다).
        assertEquals(0, rule.onAllNodes(hasText("기본 갤러리로 설정") or hasText("설정 열기")).fetchSemanticsNodes().size)
    }

    @Test fun corruptJpegShowsBrokenMarkNameAndOpenElsewhere() {
        rule.setContent { ForeignPhoto(ViewerContext.Foreign(TestForeignProvider.uri(TestForeignProvider.BROKEN).toString(), "image/jpeg"), onTap = {}) }
        rule.waitUntil(10_000) { errors.get() > 0 }
        rule.onNodeWithTag(BROKEN_PHOTO_TAG).assertIsDisplayed()
        // 파일 이름(provider 의 DISPLAY_NAME, 가운데 줄임 — 폭이 넉넉해 전부 보인다)과 버튼.
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(TestForeignProvider.BROKEN)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(TestForeignProvider.BROKEN).assertIsDisplayed()
        rule.onNodeWithText("다른 앱으로 열기").assertIsDisplayed()
        assertEquals(0, successes.get())
        assertEquals(0, rule.onAllNodes(hasTestTag(ZOOM_BADGE_TAG)).fetchSemanticsNodes().size)
    }
}

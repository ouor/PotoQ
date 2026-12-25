package app.potoq.feature.cleanup

import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.review.ReviewToken
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 한 묶음짜리 검토(흐림·오래된 캡처)의 표지를 뷰어가 [ReviewMarks] 로 읽고 바꾼다. */
class SingleReviewMarksTest {
    private val a = MediaRef(1, MediaKind.IMAGE)
    private val b = MediaRef(2, MediaKind.IMAGE)
    private val c = MediaRef(3, MediaKind.IMAGE)
    private val token = ReviewToken.of(CleanupKind.BLURRY.name, SINGLE_REVIEW_ID)

    @Test
    fun viewerSeesAndFlipsMarksInsidePinnedRange() = runBlocking {
        val marks = ReviewMarks()
        assertNull(marks.keep(token).first())

        // 모두 지울 사진에서 b 만 남김으로 바꾼 상태로 뷰어를 연다.
        val start = CandidatePick(allMode = true).toggle(b, 20)
        marks.pinSingle(CleanupKind.BLURRY, mapOf(a to 10L, b to 20L, c to 30L), start)
        assertEquals(setOf(b), marks.keep(token).first())

        marks.setKeep(token, a, keep = true)
        marks.setKeep(token, b, keep = false)
        marks.setKeep(token, a, keep = true) // 이미 남김: 그대로
        assertEquals(setOf(a), marks.keep(token).first())

        val pick = marks.currentPick(CleanupKind.BLURRY)!!
        assertEquals(2, pick.count(3))
        assertEquals(50L, pick.bytes(60))
    }

    @Test
    fun keepAllModeAndClear() = runBlocking {
        val marks = ReviewMarks()
        marks.pinSingle(CleanupKind.OLD_CAPTURE, mapOf(a to 10L, b to 20L), CandidatePick(allMode = false))
        val t = ReviewToken.of(CleanupKind.OLD_CAPTURE.name, SINGLE_REVIEW_ID)
        assertEquals(setOf(a, b), marks.keep(t).first())
        marks.setKeep(t, a, keep = false)
        assertEquals(setOf(b), marks.keep(t).first())

        marks.clear(CleanupKind.OLD_CAPTURE)
        assertNull(marks.keep(t).first())
    }
}

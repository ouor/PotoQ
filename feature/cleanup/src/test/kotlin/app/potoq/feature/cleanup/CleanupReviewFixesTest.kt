package app.potoq.feature.cleanup

import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupMember
import app.potoq.core.model.CleanupReview
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.ui.review.ReviewToken
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** cycle 2 Compose 리뷰(docs/dev/review/cycle2/compose-ui.md) Major 1~4, Minor 5 재현. */
class CleanupReviewFixesTest {
    private fun ref(id: Long) = MediaRef(id, MediaKind.IMAGE)
    private fun item(id: Long, bytes: Long = 100) =
        MediaItem(ref(id), takenAt = id * 1000, dayKey = 20261226, width = 4000, height = 3000, sizeBytes = bytes, durationMs = null, isFavorite = false, source = MediaSource.CAMERA, mime = "image/jpeg")
    private fun member(id: Long, recommended: Boolean = false, album: Boolean = false) = CleanupMember(item(id), sharpness = null, isRecommended = recommended, inUserAlbum = album)
    private fun group(id: Long, vararg m: CleanupMember) = CleanupGroup(id, CleanupKind.SIMILAR_BURST, 0, 1, m.toList(), m.sumOf { it.item.sizeBytes })
    private fun review(vararg g: CleanupGroup) = CleanupReview(CleanupKind.SIMILAR_BURST, g.toList())

    private val k = CleanupKind.SIMILAR_BURST
    private val best = member(1, recommended = true)
    private val x = member(2)
    private val y = member(3)

    /** Major 1: 분석이 묶음을 새 id 로 다시 만들어도(Fake 는 id 가 안 바뀌므로 여기서 다시 만든다) 남기기로 바꾼 사진은 남김. */
    @Test
    fun keepSurvivesRegroupWithNewId() {
        val marks = ReviewMarks()
        val before = ReviewState.of(review(group(812, best, x, y)), marks.current(k))
        assertEquals(listOf(ref(2), ref(3)), before.discard)

        marks.flip(k, ref(2), defaultKeep = ref(2) in before.bundles[0].group.reviewKeep)

        // 같은 사진들이 id 917 묶음으로 다시 나온다. 새로 들어온 사진(4)은 추천을 따른다(지울 사진).
        val after = ReviewState.of(review(group(917, best, x, y, member(4))), marks.current(k))
        assertEquals(setOf(ref(1), ref(2)), after.bundles[0].keep)
        assertEquals(listOf(ref(3), ref(4)), after.discard)

        // 사진이 다른 묶음으로 옮겨 가도 그대로.
        val split = ReviewState.of(review(group(1001, best, y), group(1002, member(5, recommended = true), x)), marks.current(k))
        assertTrue(ref(2) in split.bundles[1].keep)
    }

    /** Major 1: 뷰어 토글도 사진 단위라, 고정한 뒤 묶음 id 가 바뀌어도 검토 화면에 반영된다. */
    @Test
    fun viewerToggleAppliesAcrossRegroup() = runBlocking {
        val marks = ReviewMarks()
        val g = group(812, best, x, y)
        marks.pinGroup(k, g)
        val token = ReviewToken.of(k.name, 812)
        assertEquals(setOf(ref(1)), marks.keep(token).first())
        marks.setKeep(token, ref(3), keep = true)
        assertEquals(setOf(ref(1), ref(3)), marks.keep(token).first())
        val after = ReviewState.of(review(group(917, best, x, y)), marks.current(k))
        assertEquals(setOf(ref(1), ref(3)), after.bundles[0].keep)
    }

    /** Major 1: 프로세스가 죽었다 살아나면 SavedStateHandle 에 적어 둔 표지로 되살린다. */
    @Test
    fun marksRoundTripForSavedState() {
        val m = mapOf(ref(2) to true, ref(1) to false)
        val (keep, discard) = m.encodeMarks()
        val restored = ReviewMarks().apply { restore(k, decodeMarks(keep, discard)) }
        assertEquals(m, restored.current(k))
    }

    /** Minor 5: 같은 칸을 다음 프레임 전에 두 번 눌러도 원래대로 돌아온다(그려진 값이 아니라 지금 표지를 뒤집는다). */
    @Test
    fun quickDoubleFlipReturnsToStart() {
        val marks = ReviewMarks()
        val stale = ReviewState.of(review(group(1, best, x)), marks.current(k)).bundles[0]
        marks.flip(k, ref(2), defaultKeep = ref(2) in stale.group.reviewKeep)
        marks.flip(k, ref(2), defaultKeep = ref(2) in stale.group.reviewKeep)
        assertFalse(ref(2) in group(1, best, x).keepWith(marks.current(k)))
    }

    /** Major 2: 비교 결과는 비교한 사진에만 적용한다(5번째 이후 사진·앨범 사진의 남김은 그대로). */
    @Test
    fun compareResultOnlyTouchesComparedPhotos() {
        val keep = setOf(ref(1), ref(6), ref(7))
        val compared = listOf(ref(1), ref(2), ref(3), ref(4))
        assertEquals(setOf(ref(2), ref(6), ref(7)), applyCompareResult(keep, compared, listOf(ref(2))))
        // 비교 밖의 사진이 결과에 섞여 와도 무시한다.
        assertEquals(setOf(ref(6), ref(7)), applyCompareResult(keep, compared, listOf(ref(9))))
    }

    /** Major 3: 한 장씩 모드에서 추천(남김) 사진을 아래로 밀었다가 되돌리면 남김으로 돌아온다. */
    @Test
    fun undoRestoresKeepOfRecommended() {
        val keep = setOf(ref(1))
        val d = Decision(ref(1), keep = false, wasKept = true, wasDiscarded = false)
        val (k2, dis2) = d.undo(keep - ref(1), setOf(ref(1)))
        assertEquals(setOf(ref(1)), k2)
        assertEquals(emptySet<MediaRef>(), dis2)
        // 결정 전에 아무 표지도 없던 사진은 그대로 아무 표지 없음.
        val fresh = Decision(ref(2), keep = true, wasKept = false, wasDiscarded = false).undo(setOf(ref(2)), emptySet())
        assertEquals(emptySet<MediaRef>() to emptySet<MediaRef>(), fresh)
    }

    /** Major 4: 기간을 바꿔 후보에서 빠진 사진의 토글은 세지 않는다(하단 숫자 = 실제로 휴지통에 갈 장수). */
    @Test
    fun countsOnlyTogglesStillInCandidates() {
        // 180일 후보 a,b,c,d 에서 c,d 를 남김으로. 30일로 바꾸면 후보는 a,b 뿐.
        val pick = CandidatePick(allMode = true).toggle(ref(3), 30).toggle(ref(4), 40)
        val now30 = setOf(ref(1), ref(2))
        val shown = pick.within(now30)
        assertEquals(2, shown.count(total = 2))
        assertEquals(300L, shown.bytes(totalBytes = 300))
        // 예전 계산(교집합 없이)은 0장이라고 말했다.
        assertEquals(0, pick.count(total = 2))
    }
}

package app.potoq.feature.similar

import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.ui.format.PotoqFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2B-15 비교 보기: 배치(빈 칸 없음), 시각 오름차순, 촬영 정보 한 줄. 합성 EXIF 값으로. */
class CompareLayoutTest {
    // 412×700dp 사진 영역(SCREENS SC-06 예), 간격 4, 글줄 24. px = dp 로 둔다.
    private fun choose(vararg aspects: Float) = CompareLayouts.choose(aspects.toList(), 412f, 700f, 4f, 24f)

    @Test fun threeLandscapeGoRows() {
        val l = choose(4f / 3, 4f / 3, 4f / 3)
        assertEquals(CompareArrangement.ROWS, l.arrangement)
        assertFalse(l.showsOrder)
    }

    @Test fun threePortraitGoColumnsOnWideArea() {
        // 가로 화면(사진 영역 900×360): 세로 사진 3장은 세 칸.
        val l = CompareLayouts.choose(listOf(3f / 4, 3f / 4, 3f / 4), 900f, 360f, 4f, 24f)
        assertEquals(CompareArrangement.COLUMNS, l.arrangement)
    }

    @Test fun mixedPutsWidestOnTopAndShowsOrder() {
        // 세로 2장 + 아주 넓은 파노라마 1장(가운데 시각): 위 1 + 아래 2, 위 칸 = 파노라마.
        val l = choose(3f / 4, 3f, 3f / 4)
        assertEquals(CompareArrangement.TOP_ONE, l.arrangement)
        assertEquals(listOf(1, 0, 2), l.slots)
        assertTrue(l.showsOrder)
    }

    @Test fun everyLayoutHasNoEmptyCell() {
        for (n in 2..4) {
            val l = choose(*FloatArray(n) { 1f })
            assertEquals(n, l.slots.size)
            assertEquals((0 until n).toSet(), l.slots.toSet())
            assertEquals(n, CompareLayouts.cells(l, 412f, 700f, 4f).size)
        }
    }

    @Test fun chosenIsBestOfCandidates() {
        val a = listOf(4f / 3, 3f / 4, 3f / 4)
        val chosen = CompareLayouts.choose(a, 412f, 700f, 4f, 24f)
        val best = CompareLayouts.smallest(chosen, a, 412f, 700f, 4f, 24f)
        for (arr in listOf(CompareArrangement.ROWS, CompareArrangement.COLUMNS)) {
            assertTrue(best >= CompareLayouts.smallest(CompareLayout(arr, listOf(0, 1, 2)), a, 412f, 700f, 4f, 24f))
        }
    }

    @Test fun cellsRunInAscendingTime() {
        val items = listOf(item(3, 1_000_300), item(1, 1_000_100), item(2, 1_000_200), item(4, 1_000_100))
        assertEquals(listOf(1L, 4L, 2L, 3L), timeOrder(items).map { it.ref.id })
    }

    @Test fun shotLineFromSyntheticExif() {
        assertEquals(listOf("1/250", "ƒ/2.8", "ISO 400"), PotoqFormat.shot(1.0 / 250, 2.8f, 400))
        assertEquals(listOf("1/60", "ISO 1600"), PotoqFormat.shot(1.0 / 60, null, 1600))
        assertEquals(listOf("2초", "ƒ/8"), PotoqFormat.shot(2.0, 8f, 0))
        assertEquals(emptyList<String>(), PotoqFormat.shot(null, null, null))
    }

    private fun item(id: Long, takenAt: Long) = MediaItem(
        ref = MediaRef(id, MediaKind.IMAGE), takenAt = takenAt, dayKey = 0, width = 4000, height = 3000,
        sizeBytes = 1, durationMs = null, isFavorite = false, source = MediaSource.CAMERA, mime = "image/jpeg",
    )
}

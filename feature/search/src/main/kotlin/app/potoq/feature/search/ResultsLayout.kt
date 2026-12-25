package app.potoq.feature.search

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import app.potoq.core.model.SearchHit
import app.potoq.core.model.SearchResult
import app.potoq.core.model.SearchSort
import app.potoq.core.ui.grid.GridStep

/**
 * 관련도순(S2-02, PRD S-04 변경): 날짜 머리글 없이 점수 높은 순 하나의 격자. 첫 칸이 1위.
 * 말 없이 조건만 고른 검색이나 날짜순이면 null(날짜 묶음 그대로).
 */
internal fun flatByScore(r: SearchResult): List<SearchHit>? =
    if (r.query.sort == SearchSort.RELEVANCE && r.query.text.isNotBlank()) {
        r.groups.flatMap { it.hits }.sortedByDescending { it.score }
    } else {
        null
    }

/** 결과 격자 열 단계(S2-03): 사진 탭과 같은 3/4/6열. 월별은 없다. */
internal fun GridStep.resultsZoomIn(): GridStep = zoomIn()
internal fun GridStep.resultsZoomOut(): GridStep = zoomOut().takeUnless { it.monthly } ?: this

/** 두 손가락 핀치로 열 단계를 바꾼다. 한 손가락 스크롤·탭은 건드리지 않는다. */
internal fun Modifier.pinchColumns(current: () -> GridStep, onStep: (GridStep) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoom = 1f
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                val step = current()
                val next = when {
                    zoom > 1.35f -> step.resultsZoomIn()
                    zoom < 0.74f -> step.resultsZoomOut()
                    else -> null
                }
                if (next != null && next != step) {
                    onStep(next)
                    zoom = 1f
                }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

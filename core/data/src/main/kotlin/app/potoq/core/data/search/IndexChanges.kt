package app.potoq.core.data.search

import app.potoq.core.data.library.CHANGE_THROTTLE_MS
import app.potoq.core.data.library.throttleLatest
import app.potoq.core.database.PotoqDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** 분석이 채우는 테이블. 분석 중에는 사진마다 바뀌므로 [INDEX_REFRESH_MS] 마다 한 번만 본다. */
internal val INDEX_TABLES = setOf("vector_slot", "ocr_text", "search_fts", "media_features", "similar_group", "similar_member")

/** 분석 중 검색·정리 결과 다시 계산 간격(ms). */
internal const val INDEX_REFRESH_MS = 3_000L

/**
 * [tables] 가 바뀔 때마다(처음 포함) 방출. 사용자 변경(사진·표시·앨범)은 [CHANGE_THROTTLE_MS], 분석 색인([INDEX_TABLES])은
 * [INDEX_REFRESH_MS] 마다 많아야 한 번(코어 B 의 filterChanges 와 같은 throttleLatest).
 */
internal fun PotoqDatabase.indexAwareChanges(tables: Set<String>): Flow<Unit> {
    val user = tables - INDEX_TABLES
    val index = tables intersect INDEX_TABLES
    val flows = buildList {
        if (user.isNotEmpty()) add(invalidationTracker.createFlow(*user.toTypedArray(), emitInitialState = true).map { }.throttleLatest(CHANGE_THROTTLE_MS))
        if (index.isNotEmpty()) add(invalidationTracker.createFlow(*index.toTypedArray(), emitInitialState = user.isEmpty()).map { }.throttleLatest(INDEX_REFRESH_MS))
    }
    return merge(*flows.toTypedArray())
}

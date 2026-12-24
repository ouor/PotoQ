package app.potoq.core.data.library

import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 위치 기반 타임라인 PagingSource(ARCHITECTURE 2.9 r2). 키 = 절대 그리드 인덱스, 자리 표시자 있음, 점프 지원.
 * 이 소스 하나는 처음 읽은 레이아웃 하나에 고정된다(전체 칸 수가 바뀌지 않음). DB 가 바뀌면 바깥에서 [invalidate].
 */
internal class TimelinePagingSource(
    private val queries: TimelineQueries,
    private val filter: MediaFilter,
    private val scope: suspend () -> AlbumScope?,
) : PagingSource<Int, TimelineRow>() {

    private val lock = Mutex()
    private var snapshot: Pair<TimelineLayout, AlbumScope?>? = null

    override val jumpingSupported: Boolean get() = true

    private suspend fun snapshot() = lock.withLock {
        snapshot ?: scope().let { s -> queries.layout(filter, s) to s }.also { snapshot = it }
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, TimelineRow> {
        val (layout, albumScope) = snapshot()
        val total = layout.totalItems
        if (total == 0) return LoadResult.Page(emptyList(), null, null, 0, 0)
        val key = (params.key ?: 0).coerceIn(0, total - 1)
        val (start, end) = when (params) {
            is LoadParams.Refresh -> {
                val s = (key - params.loadSize / 2).coerceIn(0, maxOf(0, total - params.loadSize))
                s to minOf(total, s + params.loadSize)
            }
            is LoadParams.Append -> key to minOf(total, key + params.loadSize)
            is LoadParams.Prepend -> maxOf(0, key - params.loadSize) to key
        }
        val rows = queries.rows(layout, filter, albumScope, start, end) ?: return LoadResult.Invalid()
        return LoadResult.Page(
            data = rows,
            prevKey = start.takeIf { it > 0 },
            nextKey = end.takeIf { it < total },
            itemsBefore = start,
            itemsAfter = total - end,
        )
    }

    /** 화면 중앙(앵커) 인덱스를 그대로 다음 소스의 시작점으로. */
    override fun getRefreshKey(state: PagingState<Int, TimelineRow>): Int? = state.anchorPosition
}

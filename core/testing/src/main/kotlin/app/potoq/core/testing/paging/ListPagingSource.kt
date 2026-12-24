package app.potoq.core.testing.paging

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.flow.Flow
import kotlin.math.max
import kotlin.math.min

/**
 * 메모리 목록을 위치 기반(키 = 절대 인덱스, 자리 표시자 있음)으로 내보내는 PagingSource.
 * 실제 `TimelinePagingSource`(2.9)와 같은 모양이라 UI 가 빠른 스크롤·점프를 Fake 로도 시험할 수 있다.
 */
class ListPagingSource<T : Any>(private val items: List<T>) : PagingSource<Int, T>() {

    override val jumpingSupported: Boolean get() = true

    override fun getRefreshKey(state: PagingState<Int, T>): Int? =
        state.anchorPosition?.let { max(0, it - state.config.initialLoadSize / 2) }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        val (start, end) = when (params) {
            is LoadParams.Prepend -> max(0, params.key - params.loadSize) to params.key
            else -> {
                val s = (params.key ?: 0).coerceIn(0, items.size)
                s to min(items.size, s + params.loadSize)
            }
        }
        return LoadResult.Page(
            data = items.subList(start, end),
            prevKey = if (start > 0) start else null,
            nextKey = if (end < items.size) end else null,
            itemsBefore = start,
            itemsAfter = items.size - end,
        )
    }
}

/** 실제 구현과 같은 설정(2.9): pageSize 300, 자리 표시자, jumpThreshold 900, maxSize 3000. */
val PotoqPagingConfig = PagingConfig(pageSize = 300, enablePlaceholders = true, jumpThreshold = 900, maxSize = 3000)

fun <T : Any> List<T>.asPagingFlow(config: PagingConfig = PotoqPagingConfig): Flow<PagingData<T>> =
    Pager(config) { ListPagingSource(this) }.flow

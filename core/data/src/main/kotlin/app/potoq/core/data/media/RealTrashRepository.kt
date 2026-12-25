package app.potoq.core.data.media

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.CHANGE_THROTTLE_MS
import app.potoq.core.data.library.throttleLatest
import app.potoq.core.data.library.toItem
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.domain.TrashRepository
import app.potoq.core.model.TrashSummary
import app.potoq.core.model.TrashedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 휴지통(SC-13) = 시스템 휴지통 중 Potoq 가 보는 사진(미러의 `is_trashed=1`). 남은 일수가 적은 순 = 만료가 이른 순(L-trash-order).
 * 삼성 갤러리 휴지통(`Android/.Trash`)과는 따로다(ADR-0006).
 */
@Singleton
class RealTrashRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val dao: MediaDao,
    private val clock: Clock,
) : TrashRepository {

    override fun trash(): Flow<PagingData<TrashedItem>> = flow {
        var current: PagingSource<Int, TrashedItem>? = null
        val pager = Pager(PagingConfig(pageSize = 120, enablePlaceholders = true)) { TrashSource().also { current = it } }
        coroutineScope {
            launch { db.invalidationTracker.createFlow("media", emitInitialState = false).throttleLatest(CHANGE_THROTTLE_MS).collect { current?.invalidate() } }
            emitAll(pager.flow)
        }
    }

    override fun summary(): Flow<TrashSummary> =
        dao.observeTrashSummary().map { TrashSummary(it.count, it.bytes) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private inner class TrashSource : PagingSource<Int, TrashedItem>() {
        override val jumpingSupported get() = true

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, TrashedItem> {
            val total = dao.trashedCount()
            val key = (params.key ?: 0).coerceIn(0, maxOf(0, total))
            val start = if (params is LoadParams.Prepend) maxOf(0, key - params.loadSize) else key
            val size = if (params is LoadParams.Prepend) key - start else params.loadSize
            val now = clock.nowMs()
            val rows = dao.trashed(size, start).map { m ->
                val expiresAt = (m.dateExpires ?: 0) * 1000
                TrashedItem(m.toItem(isSent = false), expiresAt, ((expiresAt - now) / DAY_MS).toInt().coerceAtLeast(0))
            }
            val end = start + rows.size
            return LoadResult.Page(rows, start.takeIf { it > 0 }, end.takeIf { it < total }, start, maxOf(0, total - end))
        }

        override fun getRefreshKey(state: PagingState<Int, TrashedItem>): Int? = state.anchorPosition?.let { maxOf(0, it - 60) }
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}

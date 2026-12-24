package app.potoq.feature.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * M0 배선 확인용 사진 탭: 도메인 → Paging → 그리드가 이어지는지만 보인다(썸네일 대신 색 칸).
 * UI 담당이 SC-01 로 바꾼다. 위치 기반 Paging·머리글 칸 사용 예로 남겨 둔다.
 */
@HiltViewModel
class PhotosViewModel @Inject constructor(library: LibraryRepository) : ViewModel() {
    val layout = library.layout(MediaFilter.ALL)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineLayout.EMPTY)
    val timeline = library.timeline(MediaFilter.ALL).cachedIn(viewModelScope)
}

@Composable
fun PhotosScreen(viewModel: PhotosViewModel = hiltViewModel()) {
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val rows = viewModel.timeline.collectAsLazyPagingItems()
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(
            count = rows.itemCount,
            key = rows.itemKey { it.gridKey() },
            span = { index -> if (layout.totalItems > index && layout.isHeader(index)) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { index -> if (layout.totalItems > index && layout.isHeader(index)) "header" else "cell" },
        ) { index ->
            when (val row = rows[index]) {
                is TimelineRow.DayHeader -> Text(
                    "${row.dayKey}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
                is TimelineRow.Cell -> Box(
                    Modifier.aspectRatio(1f).padding(1.dp).background(Color.hsv((row.item.ref.id * 47 % 360).toFloat(), 0.25f, 0.85f)),
                )
                null -> Box(Modifier.aspectRatio(1f))
            }
        }
    }
}

private fun TimelineRow.gridKey(): Any = when (this) {
    is TimelineRow.DayHeader -> "h_$dayKey"
    is TimelineRow.Cell -> item.ref.id
}

package app.potoq.feature.albums

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.TrashRepository
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TrashSummary
import app.potoq.core.model.TrashedItem
import app.potoq.core.ui.selection.SelectionActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface TrashEvent {
    data class Restored(val count: Int) : TrashEvent
}

/** SC-13 휴지통. */
@HiltViewModel
class TrashViewModel @Inject constructor(
    trash: TrashRepository,
    private val actions: MediaActions,
    /** 시스템 확인·실패 문구 공통 흐름. 성공은 Done 하나뿐. */
    val actionsFlow: SelectionActions,
    /** 사용 기록(ADR-0012, 디버그만). 휴지통 비우기·되돌리기 확인 취소는 SelectionActions 가 남긴다. */
    private val usageLog: UsageLog,
) : ViewModel() {
    init {
        actionsFlow.attach(viewModelScope)
        usageLog.screen("trash")
    }

    val items: Flow<PagingData<TrashedItem>> = trash.trash().cachedIn(viewModelScope)
    val summary: StateFlow<TrashSummary> = trash.summary().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashSummary.EMPTY)

    private val _selected = MutableStateFlow<Set<MediaRef>>(emptySet())
    val selected: StateFlow<Set<MediaRef>> = _selected
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val events = Channel<TrashEvent>(Channel.BUFFERED)
    val eventFlow: Flow<TrashEvent> = events.receiveAsFlow()

    fun toggle(ref: MediaRef) {
        val next = _selected.value.let { if (ref in it) it - ref else it + ref }
        _selected.value = next
        _selectionMode.value = next.isNotEmpty()
    }

    fun startSelection() { _selectionMode.value = true }

    fun clearSelection() {
        _selected.value = emptySet()
        _selectionMode.value = false
    }

    // 끝나면(Done) 화면의 SelectionEffects onDone 이 선택을 푼다.
    fun restoreSelected() = viewModelScope.launch {
        val refs = _selected.value.toList().ifEmpty { return@launch }
        actionsFlow.handleResult(actions.restore(refs), null) {
            usageLog.action("restore", refs.size)
            events.send(TrashEvent.Restored(refs.size))
        }
    }

    fun deleteForever(refs: List<MediaRef>) = viewModelScope.launch {
        actionsFlow.handleResult(actions.deleteForever(refs), null) { usageLog.action("delete_forever", refs.size) }
    }
}

package app.potoq.feature.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.TrashRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TrashSummary
import app.potoq.core.model.TrashedItem
import app.potoq.core.ui.common.message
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
    data class Message(val text: String) : TrashEvent
}

/** SC-13 휴지통. */
@HiltViewModel
class TrashViewModel @Inject constructor(
    trash: TrashRepository,
    private val actions: MediaActions,
) : ViewModel() {
    val items: Flow<PagingData<TrashedItem>> = trash.trash().cachedIn(viewModelScope)
    val summary: StateFlow<TrashSummary> = trash.summary().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashSummary.EMPTY)

    private val _selected = MutableStateFlow<Set<MediaRef>>(emptySet())
    val selected: StateFlow<Set<MediaRef>> = _selected
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val _pending = MutableStateFlow<ActionResult.NeedsUserConfirmation?>(null)
    val pending: StateFlow<ActionResult.NeedsUserConfirmation?> = _pending
    private var restoring = 0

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

    fun restoreSelected() = viewModelScope.launch {
        val refs = _selected.value.toList()
        restoring = refs.size
        handle(actions.restore(refs))
    }

    fun deleteForever(refs: List<MediaRef>) = viewModelScope.launch {
        restoring = 0
        handle(actions.deleteForever(refs))
    }

    fun onConfirmed(granted: Boolean) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        handle(actions.complete(p.token, granted))
    }

    private suspend fun handle(result: ActionResult) {
        when (result) {
            ActionResult.Done -> {
                if (restoring > 0) events.send(TrashEvent.Restored(restoring))
                restoring = 0
                clearSelection()
            }
            is ActionResult.NeedsUserConfirmation -> _pending.value = result
            is ActionResult.Failed -> if (result.reason != FailReason.USER_CANCELLED) events.send(TrashEvent.Message(result.reason.message()))
        }
    }
}

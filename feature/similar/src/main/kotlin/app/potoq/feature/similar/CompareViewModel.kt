package app.potoq.feature.similar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.selection.SelectionActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/** 비교할 사진과 고르기 묶음(있으면). */
data class CompareArgs(val refs: List<MediaRef>, val pickGroupId: Long?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CompareViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val cleanup: CleanupRepository,
    basket: BasketRepository,
    actions: MediaActions,
    albums: AlbumRepository,
    trashWithWarnings: TrashWithWarningsUseCase,
    share: ShareUseCase,
) : ViewModel() {

    val selectionActions = SelectionActions(basket, actions, albums, trashWithWarnings, share).also { it.attach(viewModelScope) }

    private val args = MutableStateFlow<CompareArgs?>(null)

    /** 칸 순서 그대로. 지워진 사진은 빠진다. */
    val items: StateFlow<List<MediaItem>?> = args.flatMapLatest { a ->
        if (a == null) flowOf(null) else combine(a.refs.take(4).map { library.item(it) }) { arr -> arr.filterNotNull() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 고르기에서 왔으면 "선명" 추천 표지. */
    val recommended: StateFlow<Set<MediaRef>> = args.flatMapLatest { a ->
        val id = a?.pickGroupId ?: return@flatMapLatest flowOf(emptySet())
        cleanup.group(id).map { g -> g?.members?.filter { it.isRecommended }?.map { it.item.ref }?.toSet() ?: emptySet() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _keep = MutableStateFlow<Set<MediaRef>>(emptySet())
    val keep: StateFlow<Set<MediaRef>> = _keep

    private val _sync = MutableStateFlow(true)
    val sync: StateFlow<Boolean> = _sync

    val fromPick: Boolean get() = args.value?.pickGroupId != null

    fun start(a: CompareArgs, initialKeep: Set<MediaRef> = emptySet()) {
        if (args.value != null) return
        args.value = a
        _keep.value = initialKeep
    }

    fun toggleKeep(ref: MediaRef) = _keep.update { if (ref in it) it - ref else it + ref }
    fun setSync(on: Boolean) {
        _sync.value = on
    }

    /** 남기지 않은 칸을 휴지통으로(지우기 전 경고 포함). */
    fun trashRest() {
        val list = items.value ?: return
        val rest = list.map { it.ref }.filterNot { it in _keep.value }
        if (rest.isNotEmpty()) selectionActions.delete(rest)
    }
}

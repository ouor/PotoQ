package app.potoq.feature.similar

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/** 비교할 사진. [initialKeep] = 고르기·검토에서 왔을 때 지금 남김 표지(그 표지로 시작, [완료]로 결과만 돌려준다). */
data class CompareArgs(val refs: List<MediaRef>, val initialKeep: Set<MediaRef>? = null)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CompareViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val usage: UsageLog,
) : ViewModel() {

    init {
        usage.screen("Compare")
    }

    private val args = MutableStateFlow<CompareArgs?>(null)

    /** 칸 순서 그대로. 지워진 사진은 빠진다. */
    val items: StateFlow<List<MediaItem>?> = args.flatMapLatest { a ->
        if (a == null) flowOf(null) else combine(a.refs.take(4).map { library.item(it) }) { arr -> arr.filterNotNull() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _keep = MutableStateFlow<Set<MediaRef>>(emptySet())
    val keep: StateFlow<Set<MediaRef>> = _keep

    private val _sync = MutableStateFlow(true)
    val sync: StateFlow<Boolean> = _sync

    /** 고르기·검토에서 왔다: 하단은 [완료] 하나. 비교 보기는 어디서 왔든 지우지 않는다. */
    val fromPick: Boolean get() = args.value?.initialKeep != null

    fun start(a: CompareArgs) {
        if (args.value != null) return
        args.value = a
        _keep.value = a.initialKeep.orEmpty().filterTo(LinkedHashSet()) { it in a.refs }
    }

    fun toggleKeep(ref: MediaRef) {
        _keep.update { if (ref in it) it - ref else it + ref }
        usage.action("compare_toggle_keep")
    }
    fun setSync(on: Boolean) {
        _sync.value = on
    }
}

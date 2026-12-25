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
import kotlinx.coroutines.flow.mapLatest
import app.potoq.core.ui.format.PotoqFormat
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/** 비교 칸 하나: 사진과 촬영 정보 조각(셔터·조리개·ISO, 없으면 빈 목록). */
data class CompareEntry(val item: MediaItem, val shot: List<String> = emptyList())

/** 칸 순서: 찍은 시각 오름차순(같으면 id). 고르기·검토가 준 순서와 무관하다(2B-15). */
internal fun timeOrder(items: List<MediaItem>): List<MediaItem> = items.sortedWith(compareBy<MediaItem> { it.takenAt }.thenBy { it.ref.id })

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

    /** 찍은 시각 오름차순. 지워진 사진은 빠진다. 촬영 정보는 사진마다 한 번 읽어 둔다. */
    private val shots = mutableMapOf<MediaRef, List<String>>()

    val items: StateFlow<List<CompareEntry>?> = args.flatMapLatest { a ->
        if (a == null) flowOf(null) else combine(a.refs.take(4).map { library.item(it) }) { arr -> timeOrder(arr.filterNotNull()) }
    }.mapLatest { list ->
        list?.map { item ->
            val shot = shots.getOrPut(item.ref) {
                runCatching { library.details(item.ref) }.getOrNull()
                    ?.let { PotoqFormat.shot(it.exposureTimeS, it.fNumber, it.iso) }.orEmpty()
            }
            CompareEntry(item, shot)
        }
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

package app.potoq.feature.cleanup

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashPlan
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PickProgress
import app.potoq.core.ui.selection.SelectionActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class PickMode { GRID, SINGLE, COMPARE }

/** 한 장씩 모드의 한 번의 결정(되돌리기용). */
/** 한 장씩 모드의 결정 하나. 되돌리면 결정 전 표지([wasKept]/[wasDiscarded])로 돌린다. */
internal data class Decision(val ref: MediaRef, val keep: Boolean, val wasKept: Boolean, val wasDiscarded: Boolean) {
    fun undo(keep: Set<MediaRef>, discard: Set<MediaRef>): Pair<Set<MediaRef>, Set<MediaRef>> =
        (if (wasKept) keep + ref else keep - ref) to (if (wasDiscarded) discard + ref else discard - ref)
}

/** 비교 보기에서 돌아온 남김은 비교한 사진에만 적용한다(나머지 표지는 그대로). */
internal fun applyCompareResult(keep: Set<MediaRef>, compared: Collection<MediaRef>, result: Collection<MediaRef>): Set<MediaRef> =
    (keep - compared.toSet()) + result.filter { it in compared }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PickViewModel @Inject constructor(
    private val cleanup: CleanupRepository,
    private val trashWithWarnings: TrashWithWarningsUseCase,
    val selectionActions: SelectionActions,
    private val usage: UsageLog,
    /** 검토 화면(SC-12R)과 같은 표지: 묶음 종류는 여기서 바꾼 남김이 검토 화면으로 돌아간다. */
    private val reviewMarks: ReviewMarks,
) : ViewModel() {

    private var reviewKind: CleanupKind? = null

    init {
        usage.screen("Pick")
    }

    init {
        selectionActions.attach(viewModelScope)
    }

    /** 들어올 때의 묶음 순서("묶음 3 / 41" 의 분모). 정리한 묶음이 사라져도 번호는 그대로. */
    private val _order = MutableStateFlow<List<Long>>(emptyList())
    val order: StateFlow<List<Long>> = _order

    private val _index = MutableStateFlow(0)
    val index: StateFlow<Int> = _index

    val group: StateFlow<CleanupGroup?> = combine(_order, _index) { o, i -> o.getOrNull(i) }.distinctUntilChanged().flatMapLatest { id ->
        id?.let { cleanup.group(it) } ?: flowOf(null)
    }.onEach { g -> if (g != null) loadProgress(g) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _keep = MutableStateFlow<Set<MediaRef>>(emptySet())
    val keep: StateFlow<Set<MediaRef>> = _keep

    private val _discard = MutableStateFlow<Set<MediaRef>>(emptySet())
    val discard: StateFlow<Set<MediaRef>> = _discard

    private val _cursor = MutableStateFlow(0)
    val cursor: StateFlow<Int> = _cursor
    private val history = ArrayDeque<Decision>()

    private val _mode = MutableStateFlow(PickMode.GRID)
    val mode: StateFlow<PickMode> = _mode

    private val _freed = MutableStateFlow(0L)
    val freed: StateFlow<Long> = _freed

    private val _warning = MutableStateFlow<TrashPlan.NeedsChoice?>(null)
    val warning: StateFlow<TrashPlan.NeedsChoice?> = _warning

    private var loadedFor: Long? = null

    val done: Boolean get() = _order.value.isNotEmpty() && _index.value >= _order.value.size

    fun start(kind: String, groupId: Long) {
        if (_order.value.isNotEmpty()) return
        // 오늘 찍은 사진은 한 장씩으로 시작(SCREENS SC-12).
        if (kind == DAY) _mode.value = PickMode.SINGLE
        reviewKind = if (kind == DAY) null else CleanupKind.valueOf(kind).takeIf { it.isGrouped }
        viewModelScope.launch {
            val ids = if (kind == DAY) listOf(groupId) else cleanup.groupIds(CleanupKind.valueOf(kind)).first()
            val list = if (groupId in ids) ids else listOf(groupId) + ids
            _order.value = list
            _index.value = list.indexOf(groupId).coerceAtLeast(0)
        }
    }

    private suspend fun loadProgress(g: CleanupGroup) {
        if (loadedFor == g.id) return
        loadedFor = g.id
        history.clear()
        val p = cleanup.pickProgress(g.id)
        // 묶음 종류는 검토 화면과 같은 표지로 시작한다(바꾼 표지, 없으면 Core B 추천).
        // 단독 고르기는 진행 기록이 없으면 추천 1장을 미리 남긴다(처음부터 회색 버튼이 되지 않게, S2-11).
        _keep.value = reviewKind?.let { k -> g.keepWith(reviewMarks.current(k)) } ?: p?.keep ?: setOfNotNull(g.recommended)
        _discard.value = p?.discard.orEmpty()
        _cursor.value = (p?.cursor ?: 0).coerceIn(0, g.members.size)
    }

    fun setMode(m: PickMode) {
        _mode.value = m
    }

    fun toggleKeep(ref: MediaRef) {
        _keep.update { if (ref in it) it - ref else it + ref }
        _discard.update { it - ref }
        usage.action("pick_toggle_keep")
        save()
    }

    fun setKeep(refs: Set<MediaRef>) {
        _keep.value = refs
        save()
    }

    /** 비교 보기로 보낸 사진(돌아온 결과를 이 사진들에만 적용한다). */
    private var compared: List<MediaRef> = emptyList()

    fun openingCompare(refs: List<MediaRef>) {
        compared = refs
    }

    fun onCompareResult(result: Collection<MediaRef>) {
        if (compared.isEmpty()) return
        _keep.value = applyCompareResult(_keep.value, compared, result)
        _discard.update { it - compared.toSet() }
        compared = emptyList()
        usage.action("pick_compare_result", result.size)
        save()
    }

    /** 한 장씩: 위로 = 남기기, 아래로 = 정리 후보. */
    fun decide(keep: Boolean) {
        val g = group.value ?: return
        val ref = g.members.getOrNull(_cursor.value)?.item?.ref ?: return
        history.addLast(Decision(ref, keep, wasKept = ref in _keep.value, wasDiscarded = ref in _discard.value))
        usage.action(if (keep) "pick_keep" else "pick_discard")
        if (keep) {
            _keep.update { it + ref }
            _discard.update { it - ref }
        } else {
            _discard.update { it + ref }
            _keep.update { it - ref }
        }
        _cursor.update { it + 1 }
        if (_cursor.value >= g.members.size) _mode.value = PickMode.GRID
        save()
    }

    fun undoDecision() {
        val d = history.removeLastOrNull() ?: return
        usage.action("pick_undo")
        val (k, dis) = d.undo(_keep.value, _discard.value)
        _keep.value = k
        _discard.value = dis
        _cursor.update { (it - 1).coerceAtLeast(0) }
        save()
    }

    val canUndo: Boolean get() = history.isNotEmpty()

    private fun save() {
        val id = loadedFor ?: return
        val g = group.value?.takeIf { it.id == id }
        if (g != null) reviewKind?.let { reviewMarks.setGroup(it, g, _keep.value) }
        val p = PickProgress(_cursor.value, _keep.value, _discard.value)
        viewModelScope.launch { cleanup.savePick(id, p) }
    }

    fun go(delta: Int) {
        val next = (_index.value + delta).coerceIn(0, _order.value.size)
        if (next != _index.value) _index.value = next
    }

    fun skip() = go(1)

    /** 건너뛰기 버튼(지우지 않고 다음 묶음). */
    fun skipGroup() {
        usage.action("pick_skip_group")
        skip()
    }

    /** 남김을 뺀 나머지를 휴지통으로. 챙긴 사진이 섞여 있으면 경고 시트 먼저. */
    fun apply() = viewModelScope.launch {
        val g = group.value ?: return@launch
        val keep = _keep.value
        if (keep.isEmpty()) return@launch
        val rest = g.members.map { it.item.ref }.filterNot { it in keep }
        if (rest.isEmpty()) {
            skip()
            return@launch
        }
        when (val plan = trashWithWarnings.check(rest)) {
            is TrashPlan.Ready -> run(g, keep, rest)
            // RAW 짝만 걸린 경우는 묻지 않는다(묶음 적용은 묶음 사진만 보낸다, 2B-18).
            is TrashPlan.NeedsChoice -> if (plan.warnings.hasWarnings) _warning.value = plan else run(g, keep, rest)
        }
    }

    fun resolveWarning(choice: TrashChoice?) = viewModelScope.launch {
        val plan = _warning.value ?: return@launch
        _warning.value = null
        val g = group.value ?: return@launch
        when (choice) {
            null -> Unit
            TrashChoice.ALL -> run(g, _keep.value, plan.refs)
            TrashChoice.SKIP_FLAGGED -> {
                val flagged = plan.warnings.flagged
                val rest = plan.refs.filterNot { it in flagged }
                if (rest.isEmpty()) skip() else run(g, _keep.value + flagged, rest)
            }
        }
    }

    private fun run(g: CleanupGroup, keep: Set<MediaRef>, rest: List<MediaRef>) {
        val bytes = g.members.filter { it.item.ref in rest }.sumOf { it.item.sizeBytes }
        viewModelScope.launch {
            val r = cleanup.apply(g.id, keep)
            // 시스템 확인이 필요하면 승인된 뒤(Done)에만 용량을 더하고 넘어간다. 거절하면 이 묶음에 그대로 남는다.
            selectionActions.handleResult(r, rest) {
                _freed.update { it + bytes }
                usage.action("pick_apply", rest.size)
                skip()
            }
        }
    }

    companion object {
        const val DAY = "DAY"
    }
}

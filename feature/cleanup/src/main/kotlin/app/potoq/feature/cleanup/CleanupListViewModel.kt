package app.potoq.feature.cleanup

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupCard
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.review.ReviewToken
import app.potoq.core.ui.selection.SelectionActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 후보 선택: "전부 선택(제외 목록)" 또는 "고른 것만". 수만 장이어도 목록을 다 들고 있지 않는다.
 * [allMode] 이면 [toggled] 는 뺀 것, 아니면 고른 것.
 */
data class CandidatePick(val allMode: Boolean, val toggled: Map<MediaRef, Long> = emptyMap()) {
    fun isSelected(ref: MediaRef) = allMode != (ref in toggled)
    fun toggle(item: MediaItem) = toggle(item.ref, item.sizeBytes)
    fun toggle(ref: MediaRef, bytes: Long) = copy(toggled = if (ref in toggled) toggled - ref else toggled + (ref to bytes))
    fun count(total: Int) = if (allMode) (total - toggled.size).coerceAtLeast(0) else toggled.size
    fun bytes(totalBytes: Long) = if (allMode) (totalBytes - toggled.values.sum()).coerceAtLeast(0) else toggled.values.sum()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CleanupListViewModel @Inject constructor(
    private val cleanup: CleanupRepository,
    private val settings: SettingsRepository,
    val selectionActions: SelectionActions,
    private val usage: UsageLog,
    private val marks: ReviewMarks,
) : ViewModel() {

    init {
        usage.screen("CleanupList")
    }

    init {
        selectionActions.attach(viewModelScope)
    }

    private val kind = MutableStateFlow<CleanupKind?>(null)

    private val params: StateFlow<CandidateParams> = settings.settings().map { CandidateParams(it.oldCaptureDays) }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, CandidateParams())

    val items: Flow<PagingData<MediaItem>> = combine(kind.filterNotNull(), params) { k, p -> k to p }
        .flatMapLatest { (k, p) -> cleanup.candidates(k, p) }
        .cachedIn(viewModelScope)

    /** 카드 합계(전체 장수·용량). */
    val card: StateFlow<CleanupCard?> = combine(kind.filterNotNull(), params.flatMapLatest { cleanup.summaryWith(it) }) { k, s ->
        s.cards.firstOrNull { it.kind == k }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _pick = MutableStateFlow(CandidatePick(allMode = true))
    val pick: StateFlow<CandidatePick> = _pick

    /** 한 묶음짜리 검토(흐림·오래된 캡처): 표지를 [ReviewMarks] 에 둬서 뷰어 토글과 다시 열기에 그대로 남는다. */
    private val CleanupKind.isSingleReview get() = this == CleanupKind.BLURRY || this == CleanupKind.OLD_CAPTURE

    fun start(k: CleanupKind) {
        if (kind.value == k) return
        kind.value = k
        // 큰 동영상은 미리 고르지 않는다(용량만 보고 지우지 않도록).
        val initial = CandidatePick(allMode = k != CleanupKind.LARGE_VIDEO)
        if (k.isSingleReview) {
            _pick.value = marks.currentPick(k) ?: initial
            viewModelScope.launch { marks.pick(k, initial).collect { _pick.value = it } }
        } else {
            _pick.value = initial
        }
    }

    private fun setPick(p: CandidatePick) {
        _pick.value = p
        kind.value?.takeIf { it.isSingleReview }?.let { marks.setPick(it, p) }
    }

    /** 뷰어로 가기 전(한 묶음짜리 검토): 넘기는 사진과 지금 표지를 고정한다. 토큰은 [viewerToken]. */
    fun pinForViewer(items: List<MediaItem>) {
        val k = kind.value?.takeIf { it.isSingleReview } ?: return
        marks.pinSingle(k, items.associate { it.ref to it.sizeBytes }, _pick.value)
    }

    fun viewerToken(): String? = kind.value?.takeIf { it.isSingleReview }?.let { ReviewToken.of(it.name, SINGLE_REVIEW_ID) }

    /** 오래된 캡처 기준일(S2-16): 30 / 90 / 180. 바꾸면 후보·장수·용량이 다시 계산된다. */
    val days: StateFlow<Int> = params.map { it.olderThanDays }.stateIn(viewModelScope, SharingStarted.Eagerly, params.value.olderThanDays)

    fun setOldCaptureDays(days: Int) = viewModelScope.launch {
        settings.update { it.copy(oldCaptureDays = days) }
        usage.action("old_capture_days", days)
    }

    fun toggle(item: MediaItem) = setPick(_pick.value.toggle(item))

    fun selectAll(on: Boolean) = setPick(CandidatePick(allMode = on))

    /** 고른 것을 휴지통으로(경고 시트 → 10초 되돌리기). [loaded] = 지금 불러온 후보(이음, DOMAIN_API 7.2). */
    fun trash(loaded: List<MediaRef>) = viewModelScope.launch {
        val k = kind.value ?: return@launch
        val p = _pick.value
        val refs = if (p.allMode) {
            cleanup.candidateRefsOr(k, params.value, loaded).filterNot { it in p.toggled }
        } else {
            p.toggled.keys.toList()
        }
        if (refs.isNotEmpty()) selectionActions.delete(refs)
    }

    /** 휴지통으로 보낸 뒤 남은 후보(빼 둔 것·경고에서 건너뛴 것)는 선택 없이 둔다. */
    fun onTrashed() {
        val k = kind.value
        if (k != null && k.isSingleReview) {
            // 검토는 지운 뒤 닫힌다: 다음에 열면 다시 모두 지울 사진 표지로.
            marks.clear(k)
            _pick.value = CandidatePick(allMode = true)
        } else {
            _pick.value = CandidatePick(allMode = false)
        }
    }
}

package app.potoq.feature.similar

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.SimilarResult
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.ui.selection.SelectionActions
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 기준: 라이브러리 사진(최대 10장) 또는 밖에서 받은 사진 uri(R-04). */
sealed interface SimilarBasis {
    data class Refs(val refs: List<MediaRef>) : SimilarBasis
    data class External(val uri: String) : SimilarBasis
}

@HiltViewModel
class SimilarViewModel @Inject constructor(
    private val similar: SimilarRepository,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    private val basket: BasketRepository,
    val selectionActions: SelectionActions,
    private val usage: UsageLog,
) : ViewModel() {

    init {
        usage.screen("Similar")
    }

    init {
        selectionActions.attach(viewModelScope)
    }

    private var basis: SimilarBasis? = null
    private val _result = MutableStateFlow<SimilarResult?>(null)
    val result: StateFlow<SimilarResult?> = _result

    val status: StateFlow<AnalysisStatus?> = analysis.status()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val banner: StateFlow<StatusBannerKind?> = models.state().map { StatusBannerKind.from(it, null, null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selection = MutableStateFlow(MediaSelection.EMPTY)
    val selection: StateFlow<MediaSelection> = _selection
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val _moreOriginals = MutableStateFlow(false)
    val moreOriginals: StateFlow<Boolean> = _moreOriginals

    fun start(b: SimilarBasis) {
        if (basis == b) return
        basis = b
        reload()
    }

    /** 1회 계산(300ms 이내). 지움·분석 뒤에 다시. */
    fun reload() = viewModelScope.launch {
        val b = basis ?: return@launch
        val started = System.currentTimeMillis()
        val r = runCatching {
            when (b) {
                is SimilarBasis.Refs -> similar.similarTo(b.refs.take(10))
                is SimilarBasis.External -> similar.similarToExternal(b.uri)
            }
        }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            // 원인은 예외 이름만(외부 사진 주소는 남기지 않는다).
            usage.error("similar", if (b is SimilarBasis.External) "external" else "refs", e::class.simpleName)
        }.getOrNull() ?: return@launch
        _result.value = r
        // 검색어 없음: 종류·결과 수·시간만.
        usage.search(
            kind = if (b is SimilarBasis.External) "similar_external" else "similar",
            query = "",
            results = r.sameDay.size + r.otherDays.sumOf { it.hits.size },
            ms = System.currentTimeMillis() - started,
        )
    }

    fun setSelection(s: MediaSelection) {
        _selection.value = s
        _selectionMode.value = !s.isEmpty
    }

    fun startSelection() {
        _selectionMode.value = true
    }

    fun clearSelection() {
        _selection.value = MediaSelection.EMPTY
        _selectionMode.value = false
    }

    fun selectAll() {
        val r = _result.value ?: return
        _selection.value = _selection.value.plus(all(r))
        _selectionMode.value = true
    }

    /** 비교 보기에서 고른 남김으로 선택을 바꾼다. */
    fun selectRefs(refs: List<MediaRef>) {
        val r = _result.value ?: return
        val keep = refs.toSet()
        setSelection(MediaSelection.EMPTY.plus(all(r).filter { it.ref in keep }))
    }

    fun toggleMoreOriginals() = _moreOriginals.update { !it }

    fun addToBasket(ref: MediaRef) = viewModelScope.launch { basket.add(listOf(ref)) }

    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }

    companion object {
        fun all(r: SimilarResult): List<MediaItem> =
            r.originals.map { it.item } + r.sameDay.map { it.item } + r.otherDays.flatMap { g -> g.hits.map { it.item } }
    }
}

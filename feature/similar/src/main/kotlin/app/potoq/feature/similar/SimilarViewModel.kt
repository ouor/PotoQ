package app.potoq.feature.similar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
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
    albums: AlbumRepository,
    actions: MediaActions,
    trashWithWarnings: TrashWithWarningsUseCase,
    share: ShareUseCase,
) : ViewModel() {

    val selectionActions = SelectionActions(basket, actions, albums, trashWithWarnings, share).also { it.attach(viewModelScope) }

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
        _result.value = when (val b = basis ?: return@launch) {
            is SimilarBasis.Refs -> similar.similarTo(b.refs.take(10))
            is SimilarBasis.External -> similar.similarToExternal(b.uri)
        }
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

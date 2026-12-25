package app.potoq.feature.search

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.model.AccessLevel
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.FeatureState
import app.potoq.core.model.Features
import app.potoq.core.model.KindChip
import app.potoq.core.model.ParsedQuery
import app.potoq.core.model.SearchHistoryEntry
import app.potoq.core.model.SearchQuery
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SearchHomeViewModel @Inject constructor(
    val search: SearchRepository,
    private val features: FeatureAvailability,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    albums: AlbumRepository,
    private val library: LibraryRepository,
    private val permissions: PermissionState,
    private val usage: UsageLog,
    private val settings: SettingsRepository,
) : ViewModel() {

    init {
        usage.screen("SearchHome")
    }

    /** 사진 접근(SCREENS 2.2): 거부면 EmptyState, 일부만이면 상단 카드. */
    val access: StateFlow<AccessLevel?> = library.accessLevel()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refreshPermission() = viewModelScope.launch {
        permissions.refresh()
        library.refresh()
    }

    val history: StateFlow<List<SearchHistoryEntry>?> = search.history()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val featureState: StateFlow<Features?> = features.state()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val status: StateFlow<AnalysisStatus?> = analysis.status()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val downloadBytes = MutableStateFlow<Long?>(null)

    /** 분석 파일이 없을 때만: "말로 찾기 · 분석 파일 38%". 분석 진행은 칩이 맡는다. */
    val banner: StateFlow<StatusBannerKind?> = combine(models.state(), downloadBytes) { m, bytes ->
        StatusBannerKind.from(m, null, bytes)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val smartAlbums: StateFlow<List<AlbumSummary>> = albums.albums().map { it.smartAlbums }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text

    val parsed: StateFlow<ParsedQuery?> = _text.map { if (it.isBlank()) null else search.parse(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch { downloadBytes.value = models.requirements().downloadBytes }
    }

    fun setText(value: String) {
        _text.value = value
    }

    /** 입력한 말 → 질의(기간 표현은 조건으로). 빈 질의면 null. */
    fun buildQuery(raw: String = _text.value): SearchQuery? {
        if (raw.isBlank()) return null
        val p = search.parse(raw)
        return SearchQuery(text = p.remainingText, filter = DefaultFilter.copy(period = p.period?.range))
    }

    fun kindQuery(kind: KindChip) = SearchQuery(filter = DefaultFilter.copy(kinds = setOf(kind)))

    fun periodQuery(word: PeriodWord): SearchQuery? = word.range(search)?.let { SearchQuery(filter = DefaultFilter.copy(period = it)) }

    /** 기간 칩 x: 기간 말을 지우고 남은 검색어만. */
    fun dropPeriod() {
        parsed.value?.let { _text.value = it.remainingText }
    }

    fun record(query: SearchQuery) = viewModelScope.launch {
        search.recordHistory(query)
        _text.value = ""
    }

    fun deleteHistory(id: Long?) = viewModelScope.launch { search.deleteHistory(id) }

    /** 최근 검색 저장(S2-41). 끄면 Core B 가 같은 update 안에서 기록을 지운다. 설정의 스위치와 같은 값. */
    val saveHistory: StateFlow<Boolean> = settings.settings().map { it.saveSearchHistory }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** 끄면 기록을 바로 지우고 지운 개수를 [onWiped] 로 돌려준다(2B-14, 스낵바 "최근 검색 N개 지움"). */
    fun setSaveHistory(on: Boolean, onWiped: (Int) -> Unit = {}) = viewModelScope.launch {
        val wiped = settings.setSaveSearchHistory(on)
        usage.action(if (on) "search_history_on" else "search_history_off", wiped)
        if (wiped > 0) onWiped(wiped)
    }

    fun startDownload() = viewModelScope.launch { models.start(allowMetered = true) }

    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }

    fun categoriesReady(f: Features?): Boolean = f != null && f.categories != FeatureState.NEEDS_MODEL
    fun semanticReady(f: Features?): Boolean = f != null && f.textSearch != FeatureState.NEEDS_MODEL
}

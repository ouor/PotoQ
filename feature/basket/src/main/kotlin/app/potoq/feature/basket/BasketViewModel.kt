package app.potoq.feature.basket

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.MediaItem
import app.potoq.core.model.PdfFile
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.SentEvent
import app.potoq.core.model.ShareSession
import app.potoq.core.model.ShareTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface BasketEvent {
    data class Launch(val request: PlatformRequest) : BasketEvent
    data class Sent(val target: ShareTarget, val count: Int) : BasketEvent
    data class Cleared(val previous: List<MediaItem>) : BasketEvent
    data class SavedAlbum(val name: String, val id: Long) : BasketEvent
    data object PdfSaved : BasketEvent
}

/** PDF 시트 단계: 이름 정하기 → 만드는 중(12 / 46쪽) → 저장·공유. */
sealed interface PdfStage {
    data object Naming : PdfStage
    data class Building(val done: Int, val total: Int) : PdfStage
    data class Ready(val pdf: PdfFile) : PdfStage
}

@HiltViewModel
class BasketViewModel @Inject constructor(
    private val basket: BasketRepository,
    private val settings: SettingsRepository,
    private val usage: UsageLog,
) : ViewModel() {

    init {
        usage.screen("Basket")
    }

    val items: StateFlow<List<MediaItem>?> = basket.basket()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val recentTargets: StateFlow<List<ShareTarget>> = basket.recentTargets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 위치 빼기: 화면에서 바꾸기 전까지는 설정 기본값을 따른다. */
    private val stripOverride = MutableStateFlow<Boolean?>(null)
    val stripLocation: StateFlow<Boolean> = combine(settings.settings(), stripOverride) { s, o -> o ?: s.stripLocationByDefault }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _pdf = MutableStateFlow<PdfStage?>(null)
    val pdf: StateFlow<PdfStage?> = _pdf

    private val events = Channel<BasketEvent>(Channel.BUFFERED)

    /** 선택기 경로 보냄(코어가 기록) + 바로가기 경로 보냄(여기서 기록). */
    val eventFlow: Flow<BasketEvent> = merge(
        events.receiveAsFlow(),
        basket.sentEvents().map { BasketEvent.Sent(it.target, it.count) },
    )

    private var pendingDirect: Pair<ShareSession, ShareTarget>? = null

    fun setStrip(on: Boolean) {
        stripOverride.value = on
    }

    fun move(from: Int, to: Int) = viewModelScope.launch {
        val size = items.value?.size ?: return@launch
        if (from in 0 until size && to in 0 until size && from != to) {
            basket.move(from, to)
            usage.action("basket_reorder")
        }
    }

    fun remove(item: MediaItem) = viewModelScope.launch {
        basket.remove(listOf(item.ref))
        usage.action("basket_remove")
    }

    fun clear() = viewModelScope.launch {
        val prev = items.value.orEmpty()
        basket.clear()
        usage.action("basket_clear", prev.size)
        if (prev.isNotEmpty()) events.send(BasketEvent.Cleared(prev))
    }

    fun restore(prev: List<MediaItem>) = viewModelScope.launch { basket.add(prev.map { it.ref }) }

    /** 선택기로 보내기. 고른 앱 기록은 코어가 sentEvents 로 알린다. */
    fun send() = viewModelScope.launch {
        val refs = items.value?.map { it.ref }.orEmpty().ifEmpty { return@launch }
        val s = basket.prepareShare(refs, stripLocation.value)
        usage.action(if (stripLocation.value) "basket_share_strip_location" else "basket_share", refs.size)
        events.send(BasketEvent.Launch(s.request))
    }

    /** 최근 보낸 앱으로 바로. 띄운 뒤 recordSent. */
    fun sendTo(target: ShareTarget) = viewModelScope.launch {
        val refs = items.value?.map { it.ref }.orEmpty().ifEmpty { return@launch }
        val s = basket.prepareShare(refs, stripLocation.value, target)
        usage.action("basket_share_shortcut", refs.size)
        pendingDirect = s to target
        events.send(BasketEvent.Launch(s.request))
    }

    /** 공유 화면이 돌아왔을 때. 바로가기 경로만 기록한다. */
    fun onLaunched() = viewModelScope.launch {
        val (s, t) = pendingDirect ?: return@launch
        pendingDirect = null
        basket.recordSent(s, t)
        events.send(BasketEvent.Sent(t, s.refs.size))
    }

    fun saveAsAlbum(name: String) = viewModelScope.launch {
        val id = basket.saveAsAlbum(name)
        usage.action("basket_save_album", items.value?.size ?: 0)
        events.send(BasketEvent.SavedAlbum(name, id))
    }

    fun openPdf() {
        _pdf.value = PdfStage.Naming
    }

    fun closePdf() {
        _pdf.value = null
    }

    fun buildPdf(name: String) = viewModelScope.launch {
        val total = items.value?.size ?: 0
        _pdf.value = PdfStage.Building(0, total)
        val started = System.currentTimeMillis()
        // 실패(메모리·쓰기)해도 앱이 죽지 않게: 시트를 닫고 오류만 남긴다(원인은 예외 이름만, 경로 없음).
        val file = runCatching { basket.buildPdf(name) { p -> _pdf.value = PdfStage.Building(p.done, p.total) } }
            .onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                usage.error("basket", "pdf_build", e::class.simpleName)
                _pdf.value = null
            }
            .getOrNull() ?: return@launch
        usage.action("pdf_build", file.pageCount, System.currentTimeMillis() - started)
        _pdf.value = PdfStage.Ready(file)
    }

    fun savePdf(pdf: PdfFile) = viewModelScope.launch {
        when (val r = basket.savePdfToDownloads(pdf)) {
            is ActionResult.Done -> {
                _pdf.value = null
                usage.action("pdf_save", pdf.pageCount)
                events.send(BasketEvent.PdfSaved)
            }
            is ActionResult.NeedsUserConfirmation -> events.send(BasketEvent.Launch(r.request))
            is ActionResult.Failed -> {
                usage.error("basket", "pdf_save", r.reason.name)
                _pdf.value = null
            }
        }
    }

    fun sharePdf(pdf: PdfFile) = viewModelScope.launch {
        val s = basket.sharePdf(pdf)
        usage.action("pdf_share", pdf.pageCount)
        _pdf.value = null
        events.send(BasketEvent.Launch(s.request))
    }

    suspend fun currentSize(): Int = items.first { it != null }?.size ?: 0
}

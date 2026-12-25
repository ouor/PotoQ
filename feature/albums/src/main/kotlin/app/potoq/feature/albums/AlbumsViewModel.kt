package app.potoq.feature.albums

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumOverview
import app.potoq.core.model.AlbumSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AlbumsViewModel @Inject constructor(
    private val albums: AlbumRepository,
    settings: SettingsRepository,
    /** 사용 기록(ADR-0012, 디버그만). */
    private val usageLog: UsageLog,
) : ViewModel() {
    val overview: StateFlow<AlbumOverview?> = albums.albums().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val largeScreen: StateFlow<Boolean> = settings.settings().map { it.largeScreen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        usageLog.screen("albums")
    }

    // 앨범 이름은 남기지 않는다(ADR-0012).
    fun create(name: String, then: (Long) -> Unit) = viewModelScope.launch { val id = albums.create(name); usageLog.action("album_create_empty"); then(id) }
    fun rename(album: AlbumSummary, name: String) = viewModelScope.launch { album.storedId()?.let { albums.rename(it, name); usageLog.action("album_rename") } }
    fun delete(album: AlbumSummary) = viewModelScope.launch { album.storedId()?.let { albums.delete(it); usageLog.action("album_delete") } }
    fun setProtected(album: AlbumSummary, on: Boolean) = viewModelScope.launch {
        albums.setProtected(album.id, on)
        usageLog.action(if (on) "album_protect_on" else "album_protect_off")
    }
    fun setArchived(album: AlbumSummary, on: Boolean) = viewModelScope.launch {
        albums.setArchived(album.id, on)
        usageLog.action(if (on) "album_archive_on" else "album_archive_off")
    }
}

internal fun AlbumSummary.storedId(): Long? = (id as? AlbumId.Stored)?.id

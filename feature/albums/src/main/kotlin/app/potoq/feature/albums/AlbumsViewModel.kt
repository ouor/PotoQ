package app.potoq.feature.albums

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
) : ViewModel() {
    val overview: StateFlow<AlbumOverview?> = albums.albums().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val largeScreen: StateFlow<Boolean> = settings.settings().map { it.largeScreen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun create(name: String, then: (Long) -> Unit) = viewModelScope.launch { then(albums.create(name)) }
    fun rename(album: AlbumSummary, name: String) = viewModelScope.launch { album.storedId()?.let { albums.rename(it, name) } }
    fun delete(album: AlbumSummary) = viewModelScope.launch { album.storedId()?.let { albums.delete(it) } }
    fun setProtected(album: AlbumSummary, on: Boolean) = viewModelScope.launch { albums.setProtected(album.id, on) }
    fun setArchived(album: AlbumSummary, on: Boolean) = viewModelScope.launch { albums.setArchived(album.id, on) }
}

internal fun AlbumSummary.storedId(): Long? = (id as? AlbumId.Stored)?.id

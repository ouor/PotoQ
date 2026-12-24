package app.potoq.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.SheetTextButton
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.domain.PlaceRepository
import app.potoq.core.model.PlaceSuggestion
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaceSuggestionViewModel @Inject constructor(private val places: PlaceRepository) : ViewModel() {
    val suggestions: StateFlow<List<PlaceSuggestion>?> = places.suggestions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun accept(s: PlaceSuggestion, name: String, includeNearby: Boolean) = viewModelScope.launch {
        places.accept(s.id, name, if (includeNearby) s.nearbyCandidates.map { it.ref } else emptyList())
    }

    fun dismiss(s: PlaceSuggestion, forever: Boolean) = viewModelScope.launch { places.dismiss(s.id, forever) }
}

/**
 * SC-09 장소 제안: "같은 곳 312장" + 기간, 대표 6장, 이름 입력(포커스), 위치 없는 같은 날 사진(기본 끔),
 * [앨범 만들기] / [나중에] / [숨기기]. 제안이 여럿이면 "1 / 3"으로 차례로.
 */
@Composable
fun PlaceSuggestionScreen(startId: Long, back: () -> Unit, viewModel: PlaceSuggestionViewModel = hiltViewModel()) {
    val list by viewModel.suggestions.collectAsStateWithLifecycle()
    val all = list ?: return
    var index by rememberSaveable { mutableIntStateOf(all.indexOfFirst { it.id == startId }.coerceAtLeast(0)) }
    if (all.isEmpty() || index >= all.size) {
        LaunchedEffect(Unit) { back() }
        return
    }
    val s = all[index]
    var name by rememberSaveable(s.id) { mutableStateOf("") }
    var nearby by rememberSaveable(s.id) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(s.id) { runCatching { focus.requestFocus() } }
    fun next() { if (index + 1 < all.size) index++ else back() }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(R.string.place_title, PotoqFormat.photos(s.count)),
            subtitle = "${PotoqFormat.date(s.startMs)} ~ ${PotoqFormat.date(s.endMs)}" + if (all.size > 1) "  ·  ${index + 1} / ${all.size}" else "",
            onBack = back,
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Column(Modifier.clip(MaterialTheme.shapes.medium), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                s.previews.take(6).chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { ref ->
                            Box(Modifier.weight(1f).aspectRatio(1f).background(PotoqTheme.colors.photoPlaceholder)) {
                                MediaThumbnail(ref, sizePx = MediaImages.LARGE)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.place_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            if (s.nearbyCandidates.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(PotoqIcons.LocationOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(12.dp))
                    Text(
                        stringResource(R.string.place_nearby, PotoqFormat.photos(s.nearbyCandidates.size)),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Checkbox(checked = nearby, onCheckedChange = { nearby = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    s.nearbyCandidates.take(5).forEach {
                        Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(PotoqTheme.colors.photoPlaceholder)) {
                            MediaThumbnail(it.ref, sizePx = MediaImages.SMALL)
                        }
                    }
                    if (s.nearbyCandidates.size > 5) {
                        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                            Text("+${s.nearbyCandidates.size - 5}", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PotoqBigButton(stringResource(R.string.place_create), { viewModel.accept(s, name.trim(), nearby); next() }, enabled = name.isNotBlank())
            SheetSecondaryButton(stringResource(R.string.place_later), { viewModel.dismiss(s, forever = false); next() })
            SheetTextButton(stringResource(R.string.place_hide), { viewModel.dismiss(s, forever = true); next() })
        }
    }
}

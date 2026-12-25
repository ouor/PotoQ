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
import androidx.compose.foundation.layout.imePadding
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
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SheetSecondaryButton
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
class PlaceSuggestionViewModel @Inject constructor(
    private val places: PlaceRepository,
    /** 사용 기록(ADR-0012, 디버그만). 이름·위치는 남기지 않는다: 장 수와 근처 포함 여부만. */
    private val usageLog: UsageLog,
) : ViewModel() {
    val suggestions: StateFlow<List<PlaceSuggestion>?> = places.suggestions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun accept(s: PlaceSuggestion, name: String, includeNearby: Boolean) = viewModelScope.launch {
        val nearby = if (includeNearby) s.nearbyCandidates.map { it.ref } else emptyList()
        places.accept(s.id, name, nearby)
        usageLog.action("place_album_create", count = s.count + nearby.size)
        if (nearby.isNotEmpty()) usageLog.action("place_album_nearby", count = nearby.size)
    }

    fun dismiss(s: PlaceSuggestion, forever: Boolean) = viewModelScope.launch {
        places.dismiss(s.id, forever)
        usageLog.action(if (forever) "place_suggestion_never" else "place_suggestion_later")
    }

    init {
        usageLog.screen("place_suggestion")
    }
}

/**
 * SC-09 장소 제안: "같은 곳 312장" + 기간, 대표 6장, 이름 입력(포커스), 위치 없는 같은 날 사진(기본 끔),
 * [앨범 만들기] / [나중에] / [숨기기]. 제안이 여럿이면 "1 / 3"으로 차례로.
 */
@Composable
fun PlaceSuggestionScreen(startId: Long, back: () -> Unit, viewModel: PlaceSuggestionViewModel = hiltViewModel()) {
    val list by viewModel.suggestions.collectAsStateWithLifecycle()
    val all = list ?: return
    // 처리한 제안(만들기·나중에·숨기기)은 목록에서 빠진다. 저장소가 빼기 전에도 화면에서 먼저 뺀다.
    var handled by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var currentId by rememberSaveable { mutableStateOf(startId) }
    // back() 은 한 번만: 두 번 부르면 앨범 탭까지 빠져 사진 탭으로 간다.
    var left by remember { mutableStateOf(false) }
    fun leave() {
        if (!left) {
            left = true
            back()
        }
    }
    val remaining = all.filter { it.id !in handled }
    val s = remaining.firstOrNull { it.id == currentId } ?: remaining.firstOrNull()
    if (s == null) {
        LaunchedEffect(Unit) { leave() }
        return
    }
    val position = remaining.indexOf(s)
    var name by rememberSaveable(s.id) { mutableStateOf("") }
    var nearby by rememberSaveable(s.id) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(s.id) { runCatching { focus.requestFocus() } }
    fun next() {
        val after = remaining.drop(position + 1).firstOrNull() ?: remaining.take(position).firstOrNull()
        handled = handled + s.id
        if (after != null) currentId = after.id else leave()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        PotoqTopBar(
            title = stringResource(R.string.place_title, PotoqFormat.photos(s.count)),
            subtitle = "${PotoqFormat.date(s.startMs)} ~ ${PotoqFormat.date(s.endMs)}" + if (remaining.size > 1) "  ·  ${position + 1} / ${remaining.size}" else "",
            onBack = { leave() },
            // 숨기기는 되돌리기 어려운 동작이라 메뉴로(9.4): 아래 버튼은 [앨범 만들기] [닫기] 둘만.
            actions = { OverflowMenu(listOf(MenuAction(stringResource(R.string.place_hide), { viewModel.dismiss(s, forever = true); next() }))) },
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
        }
    }
}

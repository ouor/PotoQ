package app.potoq.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.foundation.clickable
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.designsystem.component.AlbumListItem
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 설정 › 분석할 폴더 한 줄. 기본은 모두 분석(새 폴더도). */
@Immutable
data class AnalysisFolderRow(
    val bucketId: Long,
    val name: String,
    val count: Int,
    val cover: MediaRef?,
    val included: Boolean,
)

/** 설정 › 분석할 폴더(0.9.0). 체크를 바꾸면 바로 저장한다(저장 버튼 없음). */
@HiltViewModel
class AnalysisFoldersViewModel @Inject constructor(
    library: LibraryRepository,
    private val analysis: AnalysisRepository,
    private val usageLog: UsageLog,
) : ViewModel() {
    /** null = 아직 불러오는 중. */
    val folders: StateFlow<List<AnalysisFolderRow>?> = library.folders()
        .map { list -> list.map { AnalysisFolderRow(it.bucketId, it.name, it.count, it.cover, included = !it.isAnalysisExcluded) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        usageLog.screen("analysis_folders")
    }

    fun setIncluded(bucketId: Long, included: Boolean) = viewModelScope.launch {
        analysis.setFolderAnalyzed(bucketId, included)
        usageLog.action(if (included) "analysis_folder_on" else "analysis_folder_off")
    }

    /** 모든 폴더 켜기·끄기(0.9.1). 바뀌는 폴더만 저장한다. */
    fun setAllIncluded(included: Boolean) = viewModelScope.launch {
        folders.value.orEmpty().filter { it.included != included }.forEach { analysis.setFolderAnalyzed(it.bucketId, included) }
        usageLog.action(if (included) "analysis_folder_all_on" else "analysis_folder_all_off")
    }
}

/** 모든 폴더 체크 상태: 다 켜짐 / 다 꺼짐 / 섞임. */
internal fun allState(rows: List<AnalysisFolderRow>): ToggleableState = when {
    rows.isNotEmpty() && rows.all { it.included } -> ToggleableState.On
    rows.none { it.included } -> ToggleableState.Off
    else -> ToggleableState.Indeterminate
}

@Composable
fun AnalysisFoldersScreen(nav: SettingsNav, viewModel: AnalysisFoldersViewModel = hiltViewModel()) {
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(title = stringResource(R.string.st_analysis_folders), onBack = nav.back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            val rows = folders.orEmpty()
            if (rows.isNotEmpty()) {
                item(key = "all") {
                    val state = allState(rows)
                    // 섞였거나 다 꺼졌으면 모두 켜고, 다 켜졌으면 모두 끈다.
                    val toggle = { viewModel.setAllIncluded(state != ToggleableState.On) }
                    ListItem(
                        modifier = Modifier.clickable(onClick = { toggle() }),
                        headlineContent = { Text(stringResource(R.string.st_analysis_folders_all)) },
                        trailingContent = { TriStateCheckbox(state = state, onClick = { toggle() }) },
                    )
                }
            }
            items(folders.orEmpty(), key = { it.bucketId }) { f ->
                AlbumListItem(
                    name = f.name,
                    count = PotoqFormat.photos(f.count),
                    onClick = { viewModel.setIncluded(f.bucketId, !f.included) },
                    trailing = { Checkbox(checked = f.included, onCheckedChange = { viewModel.setIncluded(f.bucketId, it) }) },
                ) {
                    f.cover?.let { MediaThumbnail(it) }
                }
            }
        }
    }
}

package app.potoq.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import app.potoq.R
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.PhotosKey
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.TopLevelKeys
import app.potoq.navigation.PotoqNavigator
import app.potoq.navigation.rememberNavigationState
import app.potoq.navigation.toEntries

/** 하단 탭 4개(SC-01/03/07/11). 아이콘·문구는 M0 임시, UI 담당이 디자인 시스템으로 바꾼다. */
private data class Tab(val key: NavKey, val label: Int, val icon: ImageVector)

@Suppress("DEPRECATION") // Icons.Filled.List: M0 임시 아이콘
private val Tabs = listOf(
    Tab(PhotosKey, R.string.tab_photos, Icons.Filled.Home),
    Tab(SearchKey, R.string.tab_search, Icons.Filled.Search),
    Tab(AlbumsKey, R.string.tab_albums, Icons.Filled.List),
    Tab(CleanupKey, R.string.tab_cleanup, Icons.Filled.Build),
)

@Composable
fun PotoqApp(installers: Set<EntryProviderInstaller>) {
    val state = rememberNavigationState(PhotosKey, TopLevelKeys)
    val navigator = remember(state) { PotoqNavigator(state) }
    val provider = entryProvider<NavKey> {
        installers.forEach { with(it) { install(navigator) } }
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = state.currentTopLevelKey == tab.key,
                        onClick = { navigator.navigate(tab.key) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { padding ->
        NavDisplay(
            entries = state.toEntries(provider),
            onBack = { navigator.goBack() },
            modifier = Modifier.padding(padding),
        )
    }
}

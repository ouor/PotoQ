package app.potoq.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import app.potoq.R
import app.potoq.core.designsystem.component.BasketBar
import app.potoq.core.designsystem.component.PotoqNavItem
import app.potoq.core.designsystem.component.PotoqNavigationBar
import app.potoq.core.designsystem.component.PotoqSnackbarHost
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AccessLevel
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.BasketKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.Navigator
import app.potoq.core.navigation.OnboardingKey
import app.potoq.core.navigation.PhotosKey
import app.potoq.core.navigation.SearchResultsKey
import app.potoq.core.navigation.SimilarExternalKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.TopLevelKeys
import app.potoq.core.ui.common.AppChrome
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.navigation.PotoqNavigator
import app.potoq.navigation.rememberNavigationState
import app.potoq.navigation.toEntries

/**
 * 앱 골격(DESIGN_SYSTEM 4.3): 하단 탭 4개(탭 홈에서만), 그 위 8dp 에 떠 있는 바구니 막대, 전역 스낵바.
 * 덮이는 화면(뷰어·앨범 상세·설정 …)과 선택 모드에서는 하단 탭·바구니 막대를 숨긴다.
 * 첫 실행(사진 권한 없음)이면 SC-00 을 탭 없이 전체 화면으로.
 */
@Composable
fun PotoqApp(installers: Set<EntryProviderInstaller>, viewModel: AppViewModel = hiltViewModel()) {
    val start by viewModel.start.collectAsStateWithLifecycle()
    when (start) {
        AppStart.Loading -> Box(Modifier.fillMaxSize())
        AppStart.Onboarding -> OnboardingHost(installers, onDone = viewModel::finishOnboarding)
        AppStart.Main -> MainHost(installers, viewModel)
    }
}

@Composable
private fun OnboardingHost(installers: Set<EntryProviderInstaller>, onDone: () -> Unit) {
    val navigator = remember(onDone) {
        object : Navigator {
            override fun navigate(key: NavKey) {
                if (key in TopLevelKeys) onDone()
            }
            override fun goBack() = Unit
        }
    }
    val provider = remember(installers, navigator) { entryProvider<NavKey> { installers.forEach { with(it) { install(navigator) } } } }
    // 화면 하나뿐: 전환 없음.
    NavDisplay(backStack = listOf<NavKey>(OnboardingKey), onBack = {}, entryProvider = provider)
}

private val TabIcons = listOf(
    PotoqIcons.TabPhotos to PotoqIcons.TabPhotosSelected,
    PotoqIcons.TabSearch to PotoqIcons.TabSearchSelected,
    PotoqIcons.TabAlbums to PotoqIcons.TabAlbumsSelected,
    PotoqIcons.TabCleanup to PotoqIcons.TabCleanupSelected,
)
private val TabLabels = listOf(R.string.tab_photos, R.string.tab_search, R.string.tab_albums, R.string.tab_cleanup)

@Composable
private fun MainHost(installers: Set<EntryProviderInstaller>, viewModel: AppViewModel) {
    val state = rememberNavigationState(PhotosKey, TopLevelKeys)
    val navigator = remember(state) { PotoqNavigator(state) }
    val chrome = remember { AppChrome() }
    // 한 번만 만든다: 설치 코드 안의 Flow(탭 신호 등)가 재구성마다 새로 생기지 않게.
    val provider = remember(installers, navigator) {
        entryProvider<NavKey> { installers.forEach { with(it) { install(navigator) } } }
    }
    val basket by viewModel.basket.collectAsStateWithLifecycle()
    val showTabs = state.isAtTopLevel && !chrome.bottomBarHidden
    val access by viewModel.access.collectAsStateWithLifecycle()
    // 바구니 막대는 사진을 고르는 화면에서만(S2-25): 사진 탭, 검색 결과, 앨범 상세, 비슷한 사진. 사진 접근이 없으면 없음.
    val currentKey = state.currentSubStack.lastOrNull()
    val basketHere = !chrome.bottomBarHidden && access != AccessLevel.NONE && currentKey.isPickingScreen()
    val navItems = TabLabels.mapIndexed { i, res -> PotoqNavItem(stringResource(res), TabIcons[i].first, TabIcons[i].second) }

    CompositionLocalProvider(LocalAppChrome provides chrome) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            // 바탕은 MainActivity 의 루트 Surface 가 칠한다(같은 색을 화면 전체에 두 번 칠하지 않는다).
            containerColor = Color.Transparent,
            snackbarHost = { PotoqSnackbarHost(chrome.snackbar) },
            bottomBar = {
                if (showTabs) {
                    PotoqNavigationBar(
                        items = navItems,
                        selectedIndex = TopLevelKeys.indexOf(state.currentTopLevelKey).coerceAtLeast(0),
                        onSelect = { navigator.selectTab(TopLevelKeys[it]) },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
                PotoqNavDisplay(
                    entries = state.toEntries(provider),
                    motion = navigator.motion,
                    onBack = { navigator.goBack() },
                    modifier = Modifier.fillMaxSize(),
                )
                AnimatedVisibility(
                    visible = basketHere && basket.isNotEmpty(),
                    enter = slideInVertically(tween(300)) { it * 2 },
                    exit = slideOutVertically(tween(200)) { it * 2 },
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) {
                    // 오른쪽 아래 작은 막대: 하단 탭이 없는 화면에서는 시스템 막대 위로.
                    Column(Modifier.then(if (showTabs) Modifier else Modifier.navigationBarsPadding()).padding(end = 12.dp, bottom = 8.dp)) {
                        BasketBar(
                            label = stringResource(R.string.basket_count, PotoqFormat.photos(basket.size)),
                            count = basket.size,
                            thumbnailCount = basket.size.coerceAtMost(3),
                            onClick = { navigator.navigate(BasketKey) },
                        ) { i -> basket.getOrNull(i)?.let { MediaThumbnail(it.ref) } }
                    }
                }
            }
        }
    }
}

private fun NavKey?.isPickingScreen(): Boolean =
    this == PhotosKey || this is SearchResultsKey || this is AlbumDetailKey || this is SimilarKey || this is SimilarExternalKey

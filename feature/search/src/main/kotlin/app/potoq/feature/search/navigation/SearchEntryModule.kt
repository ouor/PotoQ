package app.potoq.feature.search.navigation

import app.potoq.core.model.AlbumId
import app.potoq.core.model.MediaRefs
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.CompareKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.SearchResultsKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.search.SearchHomeScreen
import app.potoq.feature.search.SearchNav
import app.potoq.feature.search.SearchResultsNav
import app.potoq.feature.search.SearchResultsScreen
import dagger.Module
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** search 화면 등록(ADR-0011). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SearchEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        val openAlbum: (AlbumId) -> Unit = { navigator.navigate(AlbumDetailKey(it.encode())) }
        // 컴포지션 밖에서 한 번만 만든다(재구성마다 새 Flow 를 만들지 않게, lint FlowOperatorInvokedInComposition).
        val searchFocus = navigator.tabSignals.filter { it == SearchKey }.map { }
        val compareKeep = navigator.results(COMPARE_KEEP)
        entry<SearchKey> {
            SearchHomeScreen(
                SearchNav(
                    openResults = { navigator.navigate(SearchResultsKey(it.encode())) },
                    openAlbum = openAlbum,
                    openAlbumsTab = { navigator.navigate(AlbumsKey) },
                    openAnalysisSettings = { navigator.navigate(SettingsKey) },
                    focusSignals = searchFocus,
                ),
            )
        }
        entry<SearchResultsKey> { key ->
            SearchResultsScreen(
                initial = SearchQuery.decode(key.query),
                nav = SearchResultsNav(
                    back = navigator::goBack,
                    openViewer = { refs, ref -> navigator.navigate(ViewerKey(ViewerContext.Refs(refs, ref).encode())) },
                    openSimilar = { navigator.navigate(SimilarKey(MediaRefs.encode(it))) },
                    openCompare = { navigator.navigate(CompareKey(MediaRefs.encode(it))) },
                    openAlbum = openAlbum,
                    openAnalysisSettings = { navigator.navigate(SettingsKey) },
                    compareResults = compareKeep,
                ),
            )
        }
    }

    /** 비교 보기 결과 키(feature:similar 와 같은 값). */
    private const val COMPARE_KEEP = "compare.keep"
}

package app.potoq.feature.viewer.navigation

import app.potoq.core.model.MediaRefs
import app.potoq.core.model.SearchQuery
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.SearchResultsKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.viewer.ViewerNav
import app.potoq.feature.viewer.ViewerScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** SC-02 뷰어 등록(ADR-0011). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object ViewerEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        // 전환(사진 칸 ↔ 뷰어 컨테이너 변형)은 :app 의 NavMotion 이 고른다.
        entry<ViewerKey> { key ->
            ViewerScreen(
                contextArg = key.context,
                review = key.review,
                nav = ViewerNav(
                    back = { navigator.goBack() },
                    openSimilar = { navigator.navigate(SimilarKey(MediaRefs.encode(listOf(it)))) },
                    searchText = { navigator.navigate(SearchResultsKey(SearchQuery(text = it).encode())) },
                    openAnalysis = { navigator.navigate(SettingsKey) },
                ),
            )
        }
    }
}


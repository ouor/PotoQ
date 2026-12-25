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
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.navigation3.ui.NavDisplay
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
        entry<ViewerKey>(metadata = ViewerTransitions.metadata) { key ->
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

/**
 * 뷰어 전환: 기본(양쪽 700 ms 교차 페이드)은 열기 내내 그리드와 뷰어를 반투명 레이어 두 장으로 다시 그린다.
 * 열 때는 뷰어만 짧게 나타나고 그리드는 그대로 둔다. 닫을 때는 그리드를 아래에 두고 뷰어만 사라진다.
 */
private object ViewerTransitions {
    private const val MS = 150
    val metadata: Map<String, Any> =
        NavDisplay.transitionSpec { fadeIn(tween(MS)) togetherWith ExitTransition.KeepUntilTransitionsFinished } +
            NavDisplay.popTransitionSpec {
                (EnterTransition.None togetherWith fadeOut(tween(MS))).apply { targetContentZIndex = -1f }
            }
}

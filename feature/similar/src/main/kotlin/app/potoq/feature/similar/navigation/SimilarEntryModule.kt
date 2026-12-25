package app.potoq.feature.similar.navigation

import app.potoq.core.model.MediaRefs
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.CompareKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.NavResult
import app.potoq.core.navigation.Navigator
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.SimilarExternalKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.similar.COMPARE_KEEP
import app.potoq.feature.similar.CompareArgs
import app.potoq.feature.similar.CompareScreen
import app.potoq.feature.similar.SimilarBasis
import app.potoq.feature.similar.SimilarNav
import app.potoq.feature.similar.SimilarScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** similar 화면 등록(ADR-0011). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SimilarEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        // 컴포지션 밖에서 한 번만(재구성마다 새 Flow 면 화면의 수집이 매번 다시 시작된다).
        val nav = similarNav(navigator)
        entry<SimilarKey> { key -> SimilarScreen(SimilarBasis.Refs(MediaRefs.decode(key.basis)), nav) }
        entry<SimilarExternalKey> { key -> SimilarScreen(SimilarBasis.External(key.uri), nav) }
        entry<CompareKey> { key ->
            CompareScreen(CompareArgs(MediaRefs.decode(key.refs), key.keep?.let { MediaRefs.decode(it).toSet() }), onClose = { keep ->
                if (keep == null) navigator.goBack() else navigator.goBack(NavResult(COMPARE_KEEP, MediaRefs.encode(keep)))
            })
        }
    }

    private fun similarNav(navigator: Navigator) = SimilarNav(
        back = navigator::goBack,
        openViewer = { refs, start -> navigator.navigate(ViewerKey(ViewerContext.Refs(refs, start).encode())) },
        openCompare = { navigator.navigate(CompareKey(MediaRefs.encode(it))) },
        openAnalysisSettings = { navigator.navigate(SettingsKey) },
        compareResults = navigator.results(COMPARE_KEEP),
    )
}

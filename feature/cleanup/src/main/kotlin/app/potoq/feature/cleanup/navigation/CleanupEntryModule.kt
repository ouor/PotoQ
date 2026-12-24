package app.potoq.feature.cleanup.navigation

import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaRefs
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.CleanupListKey
import app.potoq.core.navigation.CompareKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.PickKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.TrashKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.cleanup.COMPARE_KEEP_RESULT
import app.potoq.feature.cleanup.CleanupListScreen
import app.potoq.feature.cleanup.CleanupNav
import app.potoq.feature.cleanup.CleanupScreen
import app.potoq.feature.cleanup.PickNav
import app.potoq.feature.cleanup.PickScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** cleanup 화면 등록(ADR-0011). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object CleanupEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        val openViewer: (List<app.potoq.core.model.MediaRef>, app.potoq.core.model.MediaRef) -> Unit = { refs, start ->
            navigator.navigate(ViewerKey(ViewerContext.Refs(refs, start).encode()))
        }
        entry<CleanupKey> {
            CleanupScreen(
                CleanupNav(
                    openPick = { kind, id -> navigator.navigate(PickKey(kind.name, id)) },
                    openList = { navigator.navigate(CleanupListKey(it.name)) },
                    openTrash = { navigator.navigate(TrashKey) },
                    openAnalysisSettings = { navigator.navigate(SettingsKey) },
                ),
            )
        }
        entry<CleanupListKey> { key ->
            CleanupListScreen(CleanupKind.valueOf(key.kind), back = navigator::goBack, openViewer = openViewer)
        }
        entry<PickKey> { key ->
            PickScreen(
                kind = key.kind,
                groupId = key.groupId,
                nav = PickNav(
                    close = navigator::goBack,
                    openViewer = openViewer,
                    openCompare = { refs, id -> navigator.navigate(CompareKey(MediaRefs.encode(refs), id)) },
                    compareResults = navigator.results(COMPARE_KEEP_RESULT),
                ),
            )
        }
    }
}

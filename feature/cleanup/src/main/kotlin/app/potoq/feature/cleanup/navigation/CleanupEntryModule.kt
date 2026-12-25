package app.potoq.feature.cleanup.navigation

import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaRefs
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.CleanupListKey
import app.potoq.core.navigation.CompareKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.NavResult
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
import app.potoq.feature.cleanup.REVIEW_TRASHED_RESULT
import app.potoq.feature.cleanup.ReviewNav
import app.potoq.feature.cleanup.ReviewScreen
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
        // 컴포지션 밖에서 한 번만(재구성마다 새 Flow 면 화면의 수집이 매번 다시 시작된다).
        val compareKeep = navigator.results(COMPARE_KEEP_RESULT)
        val reviewTrashed = navigator.results(REVIEW_TRASHED_RESULT)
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
                    openDayPick = { navigator.navigate(PickKey(PickKey.DAY, it)) },
                    reviewTrashed = reviewTrashed,
                ),
            )
        }
        entry<CleanupListKey> { key ->
            val kind = CleanupKind.valueOf(key.kind)
            // 묶음 종류(비슷한 컷·중복)는 모든 묶음을 한 번에 보는 검토(SC-12R). 나머지는 목록.
            if (kind.isGrouped) {
                ReviewScreen(
                    kind,
                    ReviewNav(
                        close = navigator::goBack,
                        closeTrashed = { refs -> navigator.goBack(NavResult(REVIEW_TRASHED_RESULT, MediaRefs.encode(refs))) },
                        openBundle = { k, id -> navigator.navigate(PickKey(k.name, id)) },
                        openViewer = openViewer,
                    ),
                )
            } else {
                CleanupListScreen(kind, back = navigator::goBack, openViewer = openViewer)
            }
        }
        entry<PickKey> { key ->
            PickScreen(
                kind = key.kind,
                groupId = key.groupId,
                nav = PickNav(
                    close = navigator::goBack,
                    openViewer = openViewer,
                    openCompare = { refs, id -> navigator.navigate(CompareKey(MediaRefs.encode(refs), id)) },
                    compareResults = compareKeep,
                ),
            )
        }
    }
}

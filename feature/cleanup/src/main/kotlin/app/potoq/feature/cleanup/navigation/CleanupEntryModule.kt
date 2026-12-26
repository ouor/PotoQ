package app.potoq.feature.cleanup.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerDestination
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
import app.potoq.feature.cleanup.SingleReviewScreen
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
            val closeTrashed: (List<app.potoq.core.model.MediaRef>) -> Unit = { refs ->
                navigator.goBack(NavResult(REVIEW_TRASHED_RESULT, MediaRefs.encode(refs)))
            }
            // 정리 카드에서 열면 그 카드가 이 화면으로 커진다(컨테이너 변형).
            Box(Modifier.fillMaxSize().containerDestination(ContainerKey.Cleanup(key.kind), MaterialTheme.colorScheme.background)) {
                // 묶음 종류(비슷한 컷·중복)는 모든 묶음을 한 번에 보는 검토(SC-12R), 흐림·오래된 캡처는 한 묶음짜리 검토.
                // 큰 동영상만 미리 고르지 않는 목록.
                if (kind.isGrouped) {
                    ReviewScreen(
                        kind,
                        ReviewNav(
                            close = navigator::goBack,
                            closeTrashed = closeTrashed,
                            openBundle = { k, id -> navigator.navigate(PickKey(k.name, id, fromReview = true)) },
                            openViewer = openViewer,
                            openReviewViewer = { refs, start, token ->
                                navigator.navigate(ViewerKey(ViewerContext.Refs(refs, start).encode(), review = token))
                            },
                        ),
                    )
                } else if (kind == CleanupKind.BLURRY || kind == CleanupKind.OLD_CAPTURE) {
                    SingleReviewScreen(
                        kind,
                        close = navigator::goBack,
                        closeTrashed = closeTrashed,
                        openViewer = openViewer,
                        openReviewViewer = { refs, start, token ->
                            navigator.navigate(ViewerKey(ViewerContext.Refs(refs, start).encode(), review = token))
                        },
                    )
                } else {
                    CleanupListScreen(kind, back = navigator::goBack, openViewer = openViewer)
                }
            }
        }
        entry<PickKey> { key ->
            PickScreen(
                kind = key.kind,
                groupId = key.groupId,
                fromReview = key.fromReview,
                nav = PickNav(
                    close = navigator::goBack,
                    openViewer = openViewer,
                    // 비교는 지우지 않는다(검토·고르기 하단 버튼 하나만 지운다): 묶음 id 없이, 지금 표지로 시작.
                    openCompare = { refs, keep -> navigator.navigate(CompareKey(MediaRefs.encode(refs), keep = MediaRefs.encode(keep.toList()))) },
                    compareResults = compareKeep,
                ),
            )
        }
    }
}

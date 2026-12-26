package app.potoq.navigation

import app.potoq.core.designsystem.theme.PotoqTransitions
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.BasketKey
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.CleanupListKey
import app.potoq.core.navigation.PhotosKey
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.SearchResultsKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.StorageKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.core.ui.motion.ContainerKey
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 화면 전환 규칙: 목록 → 상세 = 컨테이너 변형, 계층 이동 = 공유 X축, 탭 = 페이드 스루. */
class NavMotionTest {
    private val a = MediaRef(1, MediaKind.IMAGE)
    private val b = MediaRef(2, MediaKind.IMAGE)
    private fun viewer(start: MediaRef) = ViewerKey(ViewerContext.Refs(listOf(a, b), start).encode())

    @Test fun specValues() {
        assertThat(PotoqTransitions.X_AXIS_MS).isEqualTo(300)
        assertThat(PotoqTransitions.X_SHIFT).isEqualTo(0.1f)
        assertThat(PotoqTransitions.X_FADE_OUT_MS + PotoqTransitions.X_FADE_IN_MS).isEqualTo(PotoqTransitions.X_AXIS_MS)
        assertThat(PotoqTransitions.THROUGH_OUT_MS).isEqualTo(90)
        assertThat(PotoqTransitions.THROUGH_IN_MS).isEqualTo(210)
        assertThat(PotoqTransitions.THROUGH_SCALE).isEqualTo(0.92f)
    }

    @Test fun viewerOpensAsContainerAndClosesOnTheSwipedPhoto() {
        val t = NavMotionTracker()
        t.onPush(PhotosKey, viewer(a))
        assertThat(t.move).isEqualTo(NavMove.ForwardToDetail)
        assertThat(t.container.active).isEqualTo(ContainerKey.Media(a))

        t.container.viewerRef = b // 뷰어에서 넘김
        t.onBack(viewer(a), PhotosKey)
        assertThat(t.move).isEqualTo(NavMove.BackFromDetail)
        assertThat(t.container.active).isEqualTo(ContainerKey.Media(b))
    }

    @Test fun albumTileToDetailOnlyFromTileScreens() {
        val t = NavMotionTracker()
        val detail = AlbumDetailKey("x")
        t.onPush(AlbumsKey, detail)
        assertThat(t.move).isEqualTo(NavMove.ForwardToDetail)
        assertThat(t.container.active).isEqualTo(ContainerKey.Album("x"))
        t.onPush(SearchKey, detail)
        assertThat(t.move).isEqualTo(NavMove.ForwardToDetail)

        // 바구니 → 앨범은 계층 이동.
        t.onPush(BasketKey, detail)
        assertThat(t.move).isEqualTo(NavMove.Forward)
        assertThat(t.container.active).isNull()
        t.onBack(detail, BasketKey)
        assertThat(t.move).isEqualTo(NavMove.Back)

        t.onBack(detail, AlbumsKey)
        assertThat(t.move).isEqualTo(NavMove.BackFromDetail)
        assertThat(t.container.active).isEqualTo(ContainerKey.Album("x"))
    }

    @Test fun cleanupCardToList() {
        val t = NavMotionTracker()
        t.onPush(CleanupKey, CleanupListKey("DUPLICATE"))
        assertThat(t.move).isEqualTo(NavMove.ForwardToDetail)
        assertThat(t.container.active).isEqualTo(ContainerKey.Cleanup("DUPLICATE"))
    }

    @Test fun hierarchyMovesClearThePair() {
        val t = NavMotionTracker()
        t.onPush(PhotosKey, viewer(a))
        t.onPush(viewer(a), SimilarKey("[]"))
        assertThat(t.move).isEqualTo(NavMove.Forward)
        assertThat(t.container.active).isNull()
        t.onPush(SettingsKey, StorageKey)
        assertThat(t.move).isEqualTo(NavMove.Forward)
        t.onBack(SearchResultsKey("q"), SearchKey)
        assertThat(t.move).isEqualTo(NavMove.Back)
        assertThat(t.container.active).isNull()
    }

    @Test fun tabsFadeThrough() {
        val t = NavMotionTracker()
        t.onPush(PhotosKey, viewer(a))
        t.onTab()
        assertThat(t.move).isEqualTo(NavMove.Tab)
        assertThat(t.container.active).isNull()
    }

    @Test fun containerCloseKeepsTheDetailOnTop() {
        assertThat(NavMotion.transition(NavMove.BackFromDetail, pop = true).targetContentZIndex).isEqualTo(-1f)
        assertThat(NavMotion.transition(NavMove.Back, pop = true).targetContentZIndex).isEqualTo(0f)
    }

    @Test fun foreignViewerHasNoPair() {
        val key = ViewerKey(ViewerContext.Foreign("content://x/1", "image/jpeg").encode())
        assertThat(NavMotion.containerKeyOf(key)).isNull()
        assertThat(NavMotion.containerKeyOf(ViewerKey("not json"))).isNull()
    }
}

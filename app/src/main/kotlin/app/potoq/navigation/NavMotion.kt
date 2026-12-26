package app.potoq.navigation

import androidx.compose.animation.ContentTransform
import androidx.navigation3.runtime.NavKey
import app.potoq.core.designsystem.theme.PotoqTransitions
import app.potoq.core.model.MediaRef
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.CleanupListKey
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.ContainerTransformState

/** 마지막 이동의 종류. NavDisplay 의 전환 사양이 이것으로 모양을 고른다. */
enum class NavMove { Forward, ForwardToDetail, Back, BackFromDetail, Tab }

/**
 * 이동 종류 → 전환(Material 모션 패턴). 한 곳에서만 고른다.
 * - 목록 → 상세(뷰어·앨범 상세·정리 목록): 컨테이너 변형. - 탭: 페이드 스루. - 나머지: 공유 X축.
 * 되돌리기는 늘 일반 되돌리기 전환(예측 뒤로 탐색 애니메이션 없음, 매니페스트 enableOnBackInvokedCallback=false).
 */
object NavMotion {
    fun transition(move: NavMove, pop: Boolean): ContentTransform = when (move) {
        NavMove.Tab -> PotoqTransitions.fadeThrough()
        NavMove.ForwardToDetail -> PotoqTransitions.containerOpen()
        NavMove.BackFromDetail -> PotoqTransitions.containerClose()
        NavMove.Forward, NavMove.Back -> PotoqTransitions.sharedXAxis(forward = !pop)
    }

    /**
     * [from] 목록에서 [to] 상세로 가는 컨테이너 변형인가. 뷰어는 늘(사진 칸에서 열린다).
     * 앨범 상세는 앨범 타일이 있는 화면(앨범 탭·검색 홈 저장한 검색)에서, 정리 목록은 정리 탭 카드에서 열 때만.
     * 그 밖(바구니 → 앨범, 사진 탭 메뉴 → 보관함 등)은 계층 이동(공유 X축).
     */
    fun isListToDetail(from: NavKey?, to: NavKey?): Boolean = when (to) {
        is ViewerKey -> true
        is AlbumDetailKey -> from == AlbumsKey || from == SearchKey
        is CleanupListKey -> from == CleanupKey
        else -> false
    }

    /** 그 상세 화면의 짝. 뷰어는 [viewerRef](넘겨 본 지금 사진)가 있으면 그것, 없으면 처음 누른 사진. */
    fun containerKeyOf(key: NavKey?, viewerRef: MediaRef? = null): ContainerKey? = when (key) {
        is ViewerKey -> (viewerRef ?: runCatching { ViewerContext.decode(key.context).start }.getOrNull())?.let(ContainerKey::Media)
        is AlbumDetailKey -> ContainerKey.Album(key.album)
        is CleanupListKey -> ContainerKey.Cleanup(key.kind)
        else -> null
    }
}

/**
 * 내비게이터가 스택을 바꾸기 직전에 부른다: 이동 종류([move])와 컨테이너 변형의 짝([ContainerTransformState.active])을 정한다.
 * 스택 변경과 같은 스냅샷 안에서 바뀌므로 목록 칸의 공유 경계와 새 화면이 같은 프레임에 생긴다.
 */
class NavMotionTracker(val container: ContainerTransformState = ContainerTransformState()) {
    var move: NavMove = NavMove.Forward
        private set

    /** [from] = 지금 맨 위 화면, [key] = 쌓을 화면. */
    fun onPush(from: NavKey?, key: NavKey) {
        if (NavMotion.isListToDetail(from, key)) {
            move = NavMove.ForwardToDetail
            val pair = NavMotion.containerKeyOf(key)
            container.active = pair
            if (key is ViewerKey) container.viewerRef = (pair as? ContainerKey.Media)?.ref
        } else {
            move = NavMove.Forward
            container.active = null
        }
    }

    /** [top] = 지금 빠지는 화면, [below] = 그 아래(돌아갈) 화면. */
    fun onBack(top: NavKey?, below: NavKey?) {
        if (NavMotion.isListToDetail(below, top)) {
            move = NavMove.BackFromDetail
            container.active = NavMotion.containerKeyOf(top, container.viewerRef.takeIf { top is ViewerKey })
        } else {
            move = NavMove.Back
            container.active = null
        }
    }

    fun onTab() {
        move = NavMove.Tab
        container.active = null
    }
}

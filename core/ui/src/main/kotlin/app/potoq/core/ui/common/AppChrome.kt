package app.potoq.core.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 앱 골격(하단 탭·바구니 막대·스낵바)과 화면 사이의 약속. `:app` 이 만들어 내려준다.
 * - 선택 모드처럼 하단 탭 자리를 화면이 써야 할 때 [HideAppBottomBar].
 * - 화면을 떠나도 남아야 하는 스낵바(휴지통으로 옮김 → 되돌리기)는 [snackbar] 로.
 */
@Stable
class AppChrome {
    var bottomBarHidden by mutableStateOf(false)
        internal set
    val snackbar = SnackbarHostState()
}

val LocalAppChrome = staticCompositionLocalOf { AppChrome() }

/** [hidden] 인 동안 하단 탭과 바구니 막대를 숨긴다(선택 모드). */
@Composable
fun HideAppBottomBar(hidden: Boolean) {
    val chrome = LocalAppChrome.current
    DisposableEffect(hidden) {
        chrome.bottomBarHidden = hidden
        onDispose { chrome.bottomBarHidden = false }
    }
}

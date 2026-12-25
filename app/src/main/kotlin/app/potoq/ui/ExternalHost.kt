package app.potoq.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import app.potoq.R
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.PotoqSnackbarHost
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.Navigator
import app.potoq.core.navigation.SimilarExternalKey
import app.potoq.core.navigation.TopLevelKeys
import app.potoq.core.navigation.ViewerKey
import app.potoq.core.ui.common.AppChrome
import app.potoq.core.ui.common.LocalAppChrome

/** 다른 앱이 보낸 요청. 받은 사진은 저장하지 않는다(R-04). */
sealed interface ExternalRequest {
    val uri: String
    val mime: String?

    /** ACTION_VIEW, com.android.camera.action.REVIEW: 뷰어(L-13). */
    data class View(override val uri: String, override val mime: String?) : ExternalRequest

    /** ACTION_SEND image/ *: 그 사진 기준 비슷한 사진(R-04). */
    data class Send(override val uri: String, override val mime: String?) : ExternalRequest

    companion object {
        private const val ACTION_REVIEW = "com.android.camera.action.REVIEW"

        /** [typeOf]: 호출한 앱이 형식을 안 붙였을 때 uri 로 알아내기(ContentResolver.getType). */
        fun from(intent: Intent?, typeOf: (Uri) -> String? = { null }): ExternalRequest? {
            intent ?: return null
            return when (intent.action) {
                Intent.ACTION_VIEW, ACTION_REVIEW -> intent.data?.takeIf { it.isLocal() }?.let { View(it.toString(), intent.type ?: runCatching { typeOf(it) }.getOrNull()) }
                Intent.ACTION_SEND -> {
                    if (intent.type?.startsWith("image/") != true) return null
                    val stream = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    (stream ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri)
                        ?.takeIf { it.isLocal() }
                        ?.let { Send(it.toString(), intent.type) }
                }
                else -> null
            }
        }

        /** 기기 안 파일만(ADR-0007 네트워크 없음): content:// 와 file://. */
        private fun Uri.isLocal() = scheme == "content" || scheme == "file"
    }
}

/**
 * 외부 요청 전용 화면 묶음: 탭·바구니 막대 없이 뷰어(또는 받은 사진의 비슷한 사진)에서 시작한다.
 * 맨 앞 화면에서 뒤로 가면 [finish] → 호출한 앱으로 돌아간다. 탭 화면으로 가려는 이동은 [openMainApp].
 * 처음 다른 앱에서 열 때 한 번(L-13): 제목과 버튼만 있는 "기본 갤러리로 설정" 시트.
 */
@Composable
fun ExternalHost(
    installers: Set<EntryProviderInstaller>,
    request: ExternalRequest,
    resolve: suspend (ExternalRequest) -> ViewerContext,
    promptDefaultGallery: Boolean,
    onPromptShown: () -> Unit,
    openDefaultAppSettings: () -> Unit,
    openMainApp: () -> Unit,
    finish: () -> Unit,
) {
    val backStack = remember { mutableStateListOf<NavKey>() }
    LaunchedEffect(request) {
        if (backStack.isNotEmpty()) return@LaunchedEffect
        val first: NavKey = when (request) {
            is ExternalRequest.Send -> SimilarExternalKey(request.uri)
            is ExternalRequest.View -> ViewerKey(resolve(request).encode())
        }
        backStack.add(first)
    }
    val navigator = remember(backStack) {
        object : Navigator {
            override fun navigate(key: NavKey) {
                if (key in TopLevelKeys) openMainApp() else backStack.add(key)
            }

            override fun goBack() {
                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) else finish()
            }
        }
    }
    val provider = remember(installers, navigator) {
        entryProvider<NavKey> { installers.forEach { with(it) { install(navigator) } } }
    }
    val chrome = remember { AppChrome() }
    var showPrompt by rememberSaveable { mutableStateOf(promptDefaultGallery) }

    CompositionLocalProvider(LocalAppChrome provides chrome) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            containerColor = Color.Transparent,
            snackbarHost = { PotoqSnackbarHost(chrome.snackbar) },
        ) { _ ->
            if (backStack.isEmpty()) {
                // 문맥을 찾는 동안(수십 ms): 뷰어 바탕과 같은 검은 화면.
                Box(Modifier.fillMaxSize().background(Color.Black))
            } else {
                NavDisplay(backStack = backStack, onBack = { navigator.goBack() }, entryProvider = provider, modifier = Modifier.fillMaxSize())
            }
        }
        if (showPrompt && backStack.isNotEmpty()) {
            LaunchedEffect(Unit) { onPromptShown() }
            ConfirmSheet(title = stringResource(R.string.ext_default_title), onDismissRequest = { showPrompt = false }) {
                SheetPrimaryButton(stringResource(R.string.ext_default_open), onClick = {
                    showPrompt = false
                    openDefaultAppSettings()
                })
            }
        }
    }
}

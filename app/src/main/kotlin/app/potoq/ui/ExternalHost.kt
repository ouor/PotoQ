package app.potoq.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.potoq.core.designsystem.component.PotoqSnackbarHost
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.Navigator
import app.potoq.core.navigation.SimilarExternalKey
import app.potoq.core.navigation.TopLevelKeys
import app.potoq.core.navigation.ViewerKey
import app.potoq.core.ui.common.AppChrome
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.navigation.NavMotion
import app.potoq.navigation.NavMotionTracker

/** 다른 앱이 보낸 요청. 받은 사진은 저장하지 않는다(R-04). */
sealed interface ExternalRequest {
    val uri: String
    val mime: String?

    /** ACTION_VIEW, com.android.camera.action.REVIEW: 뷰어(L-13). */
    data class View(override val uri: String, override val mime: String?) : ExternalRequest

    /** ACTION_SEND image/ *: 그 사진 기준 비슷한 사진(R-04). */
    data class Send(override val uri: String, override val mime: String?) : ExternalRequest

    companion object {
        /**
         * 인텐트 → 요청. 해석 중 어떤 예외(잘못된 extra·Parcelable 등)도 null(= 닫기)로. 규칙은 [ExternalRules].
         * [typeOf] = ContentResolver.getType, [ownsAuthority] = 그 authority 를 우리 패키지가 제공하는가.
         */
        fun from(intent: Intent?, typeOf: (String) -> String?, ownsAuthority: (String) -> Boolean): ExternalRequest? = runCatching {
            intent ?: return null
            val stream: Uri? = if (intent.action == Intent.ACTION_SEND) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                }.getOrNull() ?: runCatching { intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri }.getOrNull()
            } else {
                null
            }
            val raw = (if (intent.action == Intent.ACTION_SEND) stream else intent.data)?.toString()
            // 판정과 여는 쪽이 같은 해석기를 쓴다: android.net.Uri 의 authority(ContentResolver 가 쓰는 값)가
            // 규칙의 authority 와 다르면 거부(`content://우리\x/...` 처럼 해석이 갈리는 입력).
            if (raw != null && Uri.parse(raw).authority != ExternalRules.contentAuthority(raw)) return null
            ExternalRules.decide(
                action = intent.action,
                uri = raw,
                intentType = intent.type,
                typeOf = typeOf,
                ownsAuthority = ownsAuthority,
            )
        }.getOrNull()
    }
}

/**
 * 외부 진입 규칙(ARCHITECTURE r7 2.6 "기본 갤러리·외부 인텐트"). 안드로이드 없이 시험할 수 있게 문자열만 다룬다.
 * - `content://` 만(file 스킴 없음: 호출한 앱이 우리 권한으로 우리 내부 파일을 읽게 하는 대리인 문제).
 * - 우리 패키지가 제공하는 authority 는 거부. MediaStore(`media`)는 허용.
 * - 형식은 getType 을 먼저 믿고, 없을 때만 인텐트 type. VIEW 는 image/ *·video/ *, SEND 는 image/ * 만.
 */
object ExternalRules {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_REVIEW = "com.android.camera.action.REVIEW"
    const val ACTION_SEND = "android.intent.action.SEND"

    fun decide(
        action: String?,
        uri: String?,
        intentType: String?,
        typeOf: (String) -> String?,
        ownsAuthority: (String) -> Boolean,
    ): ExternalRequest? {
        if (uri == null) return null
        val authority = contentAuthority(uri) ?: return null
        if (runCatching { ownsAuthority(authority) }.getOrDefault(true)) return null // 판정 실패도 거부
        val type = (runCatching { typeOf(uri) }.getOrNull() ?: intentType)?.lowercase()
        val image = type?.startsWith("image/") == true
        val video = type?.startsWith("video/") == true
        return when (action) {
            ACTION_VIEW, ACTION_REVIEW -> if (image || video) ExternalRequest.View(uri, type) else null
            ACTION_SEND -> if (image) ExternalRequest.Send(uri, type) else null
            else -> null
        }
    }

    /**
     * `content://<authority>/...` 의 authority, 아니면 null. android.net.Uri 처럼 `/` `\` `?` `#` 에서 끝난다
     * (CVE-2017-13274 뒤로 `\` 는 경로 시작). userinfo(`a@b`)·포트(`:`)·공백·빈 authority 거부.
     */
    fun contentAuthority(uri: String): String? {
        val prefix = "content://"
        if (!uri.startsWith(prefix, ignoreCase = true)) return null
        val rest = uri.substring(prefix.length)
        val end = rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, end)
        if (authority.isEmpty() || '@' in authority || ':' in authority || authority.any { it.isWhitespace() }) return null
        return authority
    }
}

/**
 * 외부 요청 전용 화면 묶음: 탭·바구니 막대 없이 뷰어(또는 받은 사진의 비슷한 사진)에서 시작한다.
 * 맨 앞 화면에서 뒤로 가면 [finish] → 호출한 앱으로 돌아간다. 탭 화면으로 가려는 이동은 [openMainApp].
 * 시트 없이 사진부터 보인다(L-13 변경, 2B-10). 기본 갤러리 바꾸기는 설정 › 기본 갤러리 앱에만 있다.
 */
@Composable
fun ExternalHost(
    installers: Set<EntryProviderInstaller>,
    request: ExternalRequest,
    resolve: suspend (ExternalRequest) -> ViewerContext,
    openMainApp: () -> Unit,
    finish: () -> Unit,
) {
    // 회전·다시 만들기·프로세스 종료 뒤에도 그대로(키는 직렬화된다). 받은 uri 권한은 액티비티 기록에 붙어 남는다.
    val backStack = rememberNavBackStack()
    LaunchedEffect(request) {
        if (backStack.isNotEmpty()) return@LaunchedEffect
        val first: NavKey = when (request) {
            is ExternalRequest.Send -> SimilarExternalKey(request.uri)
            is ExternalRequest.View -> ViewerKey(resolve(request).encode())
        }
        backStack.add(first)
    }
    val motion = remember { NavMotionTracker() }
    val navigator = remember(backStack) {
        object : Navigator {
            override fun navigate(key: NavKey) {
                if (key in TopLevelKeys) {
                    openMainApp()
                } else {
                    motion.onPush(backStack.lastOrNull(), key)
                    backStack.add(key)
                }
            }

            override fun goBack() {
                if (backStack.size > 1) {
                    motion.onBack(backStack.last(), backStack.getOrNull(backStack.lastIndex - 1))
                    backStack.removeAt(backStack.lastIndex)
                } else {
                    finish()
                }
            }
        }
    }
    val provider = remember(installers, navigator) {
        entryProvider<NavKey> { installers.forEach { with(it) { install(navigator) } } }
    }
    val chrome = remember { AppChrome() }

    CompositionLocalProvider(LocalAppChrome provides chrome) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            containerColor = Color.Transparent,
            snackbarHost = { PotoqSnackbarHost(chrome.snackbar) },
        ) { padding ->
            // 인셋은 0(화면마다 직접 처리): padding 은 늘 0 이지만 lint(UnusedMaterial3ScaffoldPaddingParameter) 때문에 적용한다.
            if (backStack.isEmpty()) {
                // 문맥을 찾는 동안(수십 ms): 뷰어 바탕과 같은 검은 화면.
                Box(Modifier.fillMaxSize().padding(padding).background(Color.Black))
            } else {
                // 본 화면과 같은 전환(NavMotion). 첫 화면은 전환 없이.
                PotoqTransitionLayout(motion, Modifier.fillMaxSize().padding(padding)) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { navigator.goBack() },
                        entryProvider = provider,
                        modifier = Modifier.fillMaxSize(),
                        sharedTransitionScope = this,
                        transitionSpec = { NavMotion.transition(motion.move, pop = false) },
                        popTransitionSpec = { NavMotion.transition(motion.move, pop = true) },
                        predictivePopTransitionSpec = { NavMotion.transition(motion.move, pop = true) },
                    )
                }
            }
        }
    }
}

package app.potoq

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.ui.AppViewModel
import app.potoq.ui.ExternalHost
import app.potoq.ui.ExternalRequest
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 다른 앱이 연 사진·동영상(L-13, ACTION_VIEW·REVIEW)과 받은 사진(R-04, ACTION_SEND image/ *).
 * ARCHITECTURE "기본 갤러리·외부 인텐트": 탭 없는 뷰어 단독 화면. 자기 작업(taskAffinity="")이라
 * 호출한 앱이 새 작업으로 열어도 우리 앱 작업 위에 쌓이지 않고, 닫으면 호출한 앱으로 돌아간다.
 * 사진 권한·첫 실행 여부와 관계없이 연다(받은 uri 는 호출한 앱이 읽기 권한을 준다).
 */
@AndroidEntryPoint
class ExternalActivity : ComponentActivity() {

    @Inject
    lateinit var entryInstallers: Set<@JvmSuppressWildcards EntryProviderInstaller>

    @Inject
    lateinit var viewer: ViewerRepository

    @Inject
    lateinit var usage: UsageLog

    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val firstCreate = savedInstanceState == null
        setContent {
            // 요청 판정(getType·resolveContentProvider)은 메인 밖에서: 보낸 앱의 provider 가 느리거나 멈춰도 ANR 이 없다.
            // 그동안은 뷰어 바탕과 같은 검은 화면.
            var request by remember { mutableStateOf<ExternalRequest?>(null) }
            LaunchedEffect(Unit) {
                val r = withContext(Dispatchers.IO) {
                    ExternalRequest.from(
                        intent,
                        typeOf = { contentResolver.getType(Uri.parse(it)) },
                        ownsAuthority = { packageManager.resolveContentProvider(it, 0)?.packageName == packageName },
                    )
                }
                if (r == null) {
                    usage.error("external", "rejected", intent?.action) // uri 는 남기지 않는다(2.6)
                    finish()
                } else {
                    if (firstCreate) usage.action(if (r is ExternalRequest.Send) "external_send" else "external_view")
                    request = r
                }
            }
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            PotoqTheme(dynamicColor = settings.dynamicColor, largeScreen = settings.largeScreen) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    val req = request
                    if (req == null) {
                        Box(Modifier.fillMaxSize().background(Color.Black))
                    } else {
                        ExternalHost(
                            installers = entryInstallers,
                            request = req,
                            // 문맥 찾기 실패(권한·읽기 오류)도 그 한 장 보기로: 열기 실패는 뷰어의 깨진 사진 상태가 맡는다.
                            resolve = { r -> runCatching { viewer.resolveExternal(r.uri, r.mime) }.getOrElse { app.potoq.core.model.ViewerContext.Foreign(r.uri, r.mime) } },
                            promptDefaultGallery = req is ExternalRequest.View && !settings.defaultGalleryPromptShown && !isDefaultGallery(),
                            onPromptShown = appViewModel::markDefaultGalleryPromptShown,
                            openDefaultAppSettings = ::openDefaultAppSettings,
                            openMainApp = ::openMainApp,
                            finish = ::finish,
                        )
                    }
                }
            }
        }
        window.decorView.post { window.setBackgroundDrawable(null) }
    }

    /** 사진 보기 요청을 지금 받는 앱(고르기 창이 아니라 정해진 앱)이 우리인가. */
    private fun isDefaultGallery(): Boolean = defaultViewerPackage() == packageName

    private fun defaultViewerPackage(): String? {
        val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://media/external/images/media/1"), "image/jpeg")
        val info = packageManager.resolveActivity(probe, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY) ?: return null
        val pkg = info.activityInfo?.packageName ?: return null
        // 정해진 앱이 없으면 시스템 고르기 창(android·resolver)이 돌아온다.
        return pkg.takeUnless { it == "android" || it.contains("resolver", ignoreCase = true) }
    }

    /**
     * 기본 갤러리 바꾸기: 안드로이드에는 "갤러리" 기본 앱 항목이 없다. 다른 앱이 정해져 있으면 그 앱의 정보 화면
     * (기본으로 열기 → 기본값 지우기)을, 아니면 기본 앱 설정을 연다. 다음 열기 때 고르기 창에서 Potoq "항상".
     */
    private fun openDefaultAppSettings() {
        val other = defaultViewerPackage()?.takeIf { it != packageName }
        val intent = if (other != null) {
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", other, null))
        } else {
            Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        }
        usage.action("external_default_settings")
        runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** 탭 화면(사진·찾기 …)으로 가려는 이동: 앱 본 작업을 열고 이 화면은 닫는다. */
    private fun openMainApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

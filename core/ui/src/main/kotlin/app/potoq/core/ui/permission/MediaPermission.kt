package app.potoq.core.ui.permission

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** 사진 권한 요청(2.6 권한). 이미지·동영상·부분 접근을 함께 요청한다. */
val MediaPermissions = arrayOf(
    Manifest.permission.READ_MEDIA_IMAGES,
    Manifest.permission.READ_MEDIA_VIDEO,
    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
)

/**
 * 사진 권한 요청 도우미. 결과가 오면 [onResult](보통 `PermissionState.refresh()`).
 * 두 번 거부되면 시스템이 더는 대화상자를 띄우지 않으므로 [MediaPermissionRequester.shouldOpenSettings] 가 true 가 되고
 * 버튼은 [설정 열기]로 바뀐다(SC-00, SCREENS 2.2).
 */
class MediaPermissionRequester internal constructor(
    private val requestImpl: () -> Unit,
    private val settingsImpl: () -> Unit,
    val shouldOpenSettings: Boolean,
) {
    /** 대화상자, 또는 두 번 거부 뒤에는 앱 설정 화면. */
    fun request() = if (shouldOpenSettings) settingsImpl() else requestImpl()
}

@Composable
fun rememberMediaPermissionRequester(onResult: () -> Unit): MediaPermissionRequester {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onResult)
    var denials by rememberSaveable { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val any = result[Manifest.permission.READ_MEDIA_IMAGES] == true ||
            result[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        if (!any) denials++
        callback()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { callback() }
    return remember(denials, launcher, settings) {
        MediaPermissionRequester(
            requestImpl = { launcher.launch(MediaPermissions) },
            settingsImpl = { settings.launch(appSettingsIntent(context)) },
            shouldOpenSettings = denials >= 2,
        )
    }
}

/** 알림 권한 — 분석 파일 받기를 시작할 때만 시스템 대화상자로(SC-00). 결과와 관계없이 [then] 을 부른다. */
@Composable
fun rememberNotificationPermissionThen(then: () -> Unit): () -> Unit {
    val callback by rememberUpdatedState(then)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { callback() }
    return remember(launcher) { { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) } }
}

fun appSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

/** 시스템 저장 공간 설정(공간 부족 배너 [공간 확인]). */
fun storageSettingsIntent(): Intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

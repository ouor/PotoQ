package app.potoq.core.ui.permission

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 사진 권한 요청(2.6 권한). 이미지·동영상·부분 접근을 함께 요청한다.
 * 사진 위치(EXIF GPS)도 같은 요청에 넣는다 — 별도 대화상자 없이 사진 권한과 함께 부여된다(장소 앨범·정보의 위치).
 */
val MediaPermissions = arrayOf(
    Manifest.permission.READ_MEDIA_IMAGES,
    Manifest.permission.READ_MEDIA_VIDEO,
    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    Manifest.permission.ACCESS_MEDIA_LOCATION,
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

/**
 * 사진 권한은 있는데 사진 위치 권한이 없을 때(이 권한을 요청하기 전 버전에서 사진 권한만 받은 설치본) 한 번 조용히 요청한다.
 * 사진 권한이 있으면 시스템이 대화상자 없이 부여한다. 화면에 문구를 더하지 않는다.
 */
@Composable
fun MediaLocationAccessEffect(hasPhotoAccess: Boolean, onResult: () -> Unit) {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onResult)
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { callback() }
    LaunchedEffect(hasPhotoAccess) {
        if (!hasPhotoAccess || asked) return@LaunchedEffect
        if (context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        asked = true
        launcher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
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

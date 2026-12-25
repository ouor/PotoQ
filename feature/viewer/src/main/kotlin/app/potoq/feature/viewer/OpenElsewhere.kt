package app.potoq.feature.viewer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 열 수 없는 사진(2B-11)에서 [다른 앱으로 열기]. 고르기 창에서 Potoq 자신은 뺀다(다시 열면 같은 실패로 돌아온다).
 * 받은 읽기 권한을 넘겨 준다(없던 권한은 넘겨지지 않는다: 그 앱도 못 열면 그 앱의 오류 화면).
 */
internal fun Context.openElsewhere(uri: Uri, mime: String?) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val ours = runCatching {
        packageManager.queryIntentActivities(view, 0)
            .mapNotNull { it.activityInfo }
            .filter { it.packageName == packageName }
            .map { ComponentName(it.packageName, it.name) }
    }.getOrDefault(emptyList())
    val chooser = Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ours.toTypedArray())
    runCatching { startActivity(chooser) }
}

/**
 * 다른 앱 uri 의 파일 이름(OpenableColumns.DISPLAY_NAME). 보낸 앱의 provider 는 믿지 않는다:
 * 메인 밖, 2초 안(넘으면 query 취소), 예외·빈 값은 null, 제어 문자는 빼고 255자까지. 이름은 화면에만 쓰고 남기지 않는다.
 */
internal suspend fun Context.foreignDisplayName(uri: Uri): String? = withContext(Dispatchers.IO) {
    val cancel = CancellationSignal()
    val name = withTimeoutOrNull(2_000) {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null, cancel)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()
    }
    if (name == null) cancel.cancel()
    cleanName(name)
}

/** 화면에 보일 이름으로: 제어 문자 제거, 앞뒤 공백 제거, 255자까지, 비면 null. */
internal fun cleanName(raw: String?): String? =
    raw?.filterNot { it.isISOControl() }?.trim()?.take(255)?.takeIf { it.isNotEmpty() }

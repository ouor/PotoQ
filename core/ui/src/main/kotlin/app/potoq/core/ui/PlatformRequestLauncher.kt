package app.potoq.core.ui

import android.content.Intent
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.potoq.core.model.PlatformRequest

/**
 * 도메인의 [PlatformRequest] 를 띄우는 도우미(ARCHITECTURE 5.1 `NeedsUserConfirmation`).
 *
 * ```
 * val launcher = rememberPlatformRequestLauncher { granted -> viewModel.complete(token, granted) }
 * if (result is ActionResult.NeedsUserConfirmation) launcher.launch(result.request)
 * ```
 * - `IntentSender`(MediaStore 휴지통·즐겨찾기·삭제 요청) → 시스템 확인 대화상자, 결과 RESULT_OK = 승인.
 * - `Intent`(공유 선택기) → 그대로 시작, 결과는 항상 승인으로 돌려준다(선택한 앱은 별도 콜백).
 * - 그 밖 → [PlatformRequestPolicy.approveUnknown] 이 판단한다. 기본값은 거절(실패 쪽으로 닫는다).
 *   디버그 빌드만 Fake 의 가짜 요청을 승인하도록 바꾼다(`app/src/debug/.../VariantInit`).
 */
object PlatformRequestPolicy {
    /** 모르는 handle 을 승인할지. 릴리스는 늘 거절 — 사용자 확인 없이 지우는 일이 없게. */
    @Volatile
    var approveUnknown: (handle: Any) -> Boolean = { false }
}

class PlatformRequestLauncher internal constructor(private val launchImpl: (PlatformRequest) -> Unit) {
    fun launch(request: PlatformRequest) = launchImpl(request)
}

@Composable
fun rememberPlatformRequestLauncher(onResult: (granted: Boolean) -> Unit): PlatformRequestLauncher {
    val callback = rememberUpdatedState(onResult)
    val senderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        callback.value(it.resultCode == android.app.Activity.RESULT_OK)
    }
    val intentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        callback.value(true)
    }
    return remember(senderLauncher, intentLauncher) {
        PlatformRequestLauncher { request ->
            when (val handle = request.handle) {
                is IntentSender -> senderLauncher.launch(IntentSenderRequest.Builder(handle).build())
                is Intent -> intentLauncher.launch(handle)
                else -> callback.value(PlatformRequestPolicy.approveUnknown(handle))
            }
        }
    }
}

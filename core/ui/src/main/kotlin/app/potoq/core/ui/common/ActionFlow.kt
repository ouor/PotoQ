package app.potoq.core.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.potoq.core.model.ActionResult
import app.potoq.core.model.FailReason
import app.potoq.core.ui.rememberPlatformRequestLauncher

/**
 * 시스템 확인 대화상자 처리(DOMAIN_API 0장 표준 흐름)를 화면에서 한 줄로:
 * [pending] 이 생기면 띄우고 결과를 [onResult] 로 돌려준다(ViewModel 이 `complete(token, granted)`).
 */
@Composable
fun PlatformConfirmationEffect(pending: ActionResult.NeedsUserConfirmation?, onResult: (granted: Boolean) -> Unit) {
    val callback by rememberUpdatedState(onResult)
    val launcher = rememberPlatformRequestLauncher { callback(it) }
    LaunchedEffect(pending) { pending?.let { launcher.launch(it.request) } }
}

/** 실패 사유 → 짧은 화면 문구(명사형). */
fun FailReason.message(): String = when (this) {
    FailReason.NOT_FOUND -> "사진 없음"
    FailReason.PERMISSION_DENIED -> "권한 없음"
    FailReason.USER_CANCELLED -> "취소됨"
    FailReason.STORAGE_FULL -> "공간 부족"
    FailReason.IO_ERROR, FailReason.UNKNOWN -> "실패"
    FailReason.UNSUPPORTED -> "지원하지 않는 형식"
    FailReason.MODEL_NOT_READY -> "분석 파일 준비 중"
    FailReason.INVALID_INPUT -> "입력 확인"
}

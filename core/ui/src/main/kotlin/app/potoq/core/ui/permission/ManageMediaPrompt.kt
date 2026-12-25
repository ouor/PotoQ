package app.potoq.core.ui.permission

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.ui.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * "미디어 관리" 안내(팀장 판정 Q-A4): **첫 삭제가 끝난 뒤 한 번만**, 시스템 설정으로 가는 버튼 하나짜리 시트.
 * 삭제를 막지 않는다(휴지통 이동이 끝난 다음에 뜬다). 이미 허용했거나 한 번 보였으면 다시 뜨지 않는다.
 *
 * ```
 * val manageMedia = rememberManageMediaPrompt()
 * SelectionEffects(controller, onDone = ..., onTrashed = { manageMedia.onTrashed() })
 * ```
 */
class ManageMediaPrompt internal constructor(private val onTrashedImpl: () -> Unit) {
    fun onTrashed() = onTrashedImpl()
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ManageMediaEntryPoint {
    fun settings(): SettingsRepository
    fun permissions(): PermissionState
}

@Composable
fun rememberManageMediaPrompt(): ManageMediaPrompt {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var visible by rememberSaveable { mutableStateOf(false) }
    val entry = remember(context) { EntryPointAccessors.fromApplication(context.applicationContext, ManageMediaEntryPoint::class.java) }

    if (visible) {
        val close = {
            visible = false
            scope.launch { entry.settings().update { it.copy(manageMediaPromptShown = true) } }
        }
        ConfirmSheet(title = stringResource(R.string.ui_manage_media_title), onDismissRequest = { close() }) {
            SheetPrimaryButton(stringResource(R.string.ui_manage_media_open), {
                close()
                runCatching { context.startActivity(manageMediaIntent(context)) }
            })
        }
    }

    return remember(entry) {
        ManageMediaPrompt {
            scope.launch {
                if (entry.settings().settings().first().manageMediaPromptShown) return@launch
                if (entry.permissions().manageMediaGranted().first()) return@launch
                visible = true
            }
        }
    }
}

/** 시스템 "미디어 관리" 설정(이 앱 항목). */
fun manageMediaIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

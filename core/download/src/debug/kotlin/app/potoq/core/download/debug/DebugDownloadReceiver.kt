package app.potoq.core.download.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.ModelInstaller
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 디버그 전용: adb 로 받기를 시작·취소·다시 받기하고 상태를 logcat(`Potoq/DownloadTest`)으로 본다.
 * UIDT 는 앱이 보일 때만 예약되므로 앱을 앞에 띄운 채 보낸다(scripts/dev/model-test-server.py 안내).
 *
 *   adb -s s23u:42661 shell am broadcast -a app.potoq.debug.DOWNLOAD -p app.potoq.debug --es op start [--ez metered true]
 *   ... --es op cancel | redownload
 */
@AndroidEntryPoint
class DebugDownloadReceiver : BroadcastReceiver() {
    @Inject lateinit var installer: ModelInstaller

    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val op = intent.getStringExtra("op") ?: "start"
        val metered = intent.getBooleanExtra("metered", true)
        val pending = goAsync()
        watch(installer, scope)
        scope.launch {
            try {
                val result = when (op) {
                    "start" -> installer.start(metered).name
                    "redownload" -> installer.redownload(metered).name
                    "cancel" -> installer.cancel().let { "CANCELLED" }
                    else -> "unknown op $op"
                }
                PotoqLog.i(TAG) { "op=$op metered=$metered -> $result" }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "DownloadTest"
        private var watcher: Job? = null

        fun watch(installer: ModelInstaller, scope: CoroutineScope) {
            if (watcher?.isActive == true) return
            watcher = scope.launch { installer.state.onEach { PotoqLog.i(TAG) { "state=$it" } }.collect() }
        }
    }
}

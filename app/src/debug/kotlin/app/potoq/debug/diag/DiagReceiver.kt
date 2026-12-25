package app.potoq.debug.diag

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.diag.DiagArgs
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.log.PotoqLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * 디버그 전용 adb 명령 수신기 하나(ADR-0012, ARCHITECTURE 13.3). DUMP 권한이라 adb shell 만 보낼 수 있다.
 *
 *   adb -s <기기> shell am broadcast -a app.potoq.debug.DIAG -p com.ouor.potoq.debug --es cmd 'help'
 *
 * 결과 한 줄은 브로드캐스트 result data(`am broadcast` 출력의 data="…")와 logcat `Potoq/Diag` 에 같이 나온다.
 */
@AndroidEntryPoint
class DiagReceiver : BroadcastReceiver() {
    @Inject lateinit var commands: Set<@JvmSuppressWildcards DiagCommand>

    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val line = intent.getStringExtra(EXTRA_CMD)?.trim().orEmpty().ifEmpty { "help" }
        val pending = goAsync()
        scope.launch {
            val started = System.nanoTime()
            val result = try {
                withTimeoutOrNull(REPLY_WITHIN_MS) { dispatch(line) } ?: "err timeout (${REPLY_WITHIN_MS} ms): long work must start and return"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PotoqLog.w(TAG, e) { "command failed: ${line.substringBefore(' ')}" }
                "err ${e.javaClass.simpleName}: ${e.message.orEmpty().take(200)}"
            }
            PotoqLog.i(TAG) { "${line.substringBefore(' ')} -> $result (${(System.nanoTime() - started) / 1_000_000} ms)" }
            pending.resultCode = if (result.startsWith("ok")) 0 else 1
            pending.resultData = result
            pending.finish()
        }
    }

    private suspend fun dispatch(line: String): String {
        val words = runCatching { DiagArgs.split(line) }.getOrElse { return "err ${it.message}" }
        val name = words.firstOrNull() ?: return help()
        if (name == "help") return help()
        val byName = commands.groupBy { it.name }
        byName.filterValues { it.size > 1 }.keys.firstOrNull()?.let { return "err duplicate command '$it'" }
        val command = byName[name]?.single() ?: return "err unknown command '$name' (try help)"
        return command.run(words.drop(1))
    }

    private fun help(): String {
        val lines = commands.sortedBy { it.name }.map { it.usage }
        lines.forEach { u -> PotoqLog.i(TAG) { u } }
        return "ok ${lines.size} commands: ${commands.map { it.name }.sorted().joinToString(" ")} (usage in logcat Potoq/Diag)"
    }

    companion object {
        const val ACTION = "app.potoq.debug.DIAG"
        const val EXTRA_CMD = "cmd"
        private const val TAG = "Diag"
        private const val REPLY_WITHIN_MS = 9_000L
    }
}

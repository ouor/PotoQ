package app.potoq.core.download.debug

import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.diag.DiagArgs
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.ModelInstaller
import app.potoq.core.download.NetworkLog
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 디버그 전용 받기 명령(ADR-0012, 예전 DebugDownloadReceiver). UIDT 는 앱이 보일 때만 예약되므로 앱을 앞에 띄운 채 보낸다.
 *   download start|redownload [--wifi-only] | cancel | watch
 * 상태 변화는 logcat `Potoq/Download`.
 */
@Singleton
class DownloadCommand @Inject constructor(
    private val installer: ModelInstaller,
    @ApplicationScope private val scope: CoroutineScope,
) : DiagCommand {
    override val name = "download"
    override val usage = "download start|redownload [--wifi-only] | cancel | watch  — 모델 받기(앱을 앞에 띄운 채), 상태는 Potoq/Download"
    private var watcher: Job? = null

    override suspend fun run(args: List<String>): String {
        val metered = !DiagArgs.flag(args, "wifi-only")
        val op = args.firstOrNull() ?: return "err usage: $usage"
        val result = when (op) {
            "start" -> installer.start(metered).name
            "redownload" -> installer.redownload(metered).name
            "cancel" -> installer.cancel().let { "CANCELLED" }
            "watch" -> "WATCHING"
            else -> return "err usage: $usage"
        }
        watch()
        return "ok $op metered=$metered -> $result"
    }

    @Synchronized
    private fun watch() {
        if (watcher?.isActive == true) return
        watcher = scope.launch { installer.state.collect { s -> PotoqLog.i(TAG) { "state=$s" } } }
    }

    private companion object {
        const val TAG = "Download"
    }
}

/** `model sideload`: model-inbox 를 검증·설치(해시 계산이 길어 시작만 하고 돌아온다, 결과는 Potoq/Sideload). */
class ModelCommand @Inject constructor(
    private val sideloader: DebugModelSideloader,
    @ApplicationScope private val scope: CoroutineScope,
) : DiagCommand {
    override val name = "model"
    override val usage = "model sideload  — model-inbox 검증·설치(scripts/dev/push-models.ps1), 결과는 Potoq/Sideload"

    override suspend fun run(args: List<String>): String {
        if (args.firstOrNull() != "sideload") return "err usage: $usage"
        val inbox = sideloader.inbox() ?: return "err no external files dir"
        scope.launch(Dispatchers.IO) {
            runCatching { sideloader.importFromInbox() }.onFailure { PotoqLog.e("Sideload", it) { "sideload failed" } }
        }
        return "ok started (inbox ${inbox.name}), watch Potoq/Sideload"
    }
}

/** `state download`: 받기 상태와 연결 기록 합계. */
class DownloadStateSection @Inject constructor(
    private val installer: ModelInstaller,
    private val networkLog: NetworkLog,
) : DiagStateSection {
    override val title = "download"

    override suspend fun lines(): List<String> = listOf(
        "state=${installer.state.first()}",
        "network log: sent=${networkLog.totalBytesSent().first()} B",
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadDiagModule {
    @Binds @IntoSet abstract fun download(c: DownloadCommand): DiagCommand

    @Binds @IntoSet abstract fun model(c: ModelCommand): DiagCommand

    @Binds @IntoSet abstract fun state(s: DownloadStateSection): DiagStateSection
}

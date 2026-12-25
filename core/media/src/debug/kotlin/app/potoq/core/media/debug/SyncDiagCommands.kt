package app.potoq.core.media.debug

import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.diag.DiagArgs
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.AccessLevel
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * `sync now [--full]`(ARCHITECTURE 13.3, 디버그 전용). 동기화를 돌리고 끝나면 개수·시간을 한 줄로 돌려준다.
 * 8 s 안에 끝나지 않으면(큰 전체 동기화) 시작만 알리고, 볼륨별 결과는 logcat `Potoq/Sync`.
 * `--full` 은 sync_state 를 지워 모든 볼륨을 전체로 다시 읽는다(미러 행·분석 결과는 남는다).
 */
class SyncCommand @Inject constructor(
    private val syncer: MediaSyncer,
    private val access: MediaAccess,
    @ApplicationScope private val scope: CoroutineScope,
) : DiagCommand {
    override val name = "sync"
    override val usage = "sync now [--full]  — MediaStore 동기화, 끝나면 개수·시간(볼륨별은 Potoq/Sync)"

    override suspend fun run(args: List<String>): String {
        if (args.firstOrNull() != "now") return "err usage: $usage"
        val full = DiagArgs.flag(args, "full")
        if (access.level() == AccessLevel.NONE) return "err no photo access (sync skipped)"
        val before = syncer.lastStats.value
        scope.launch {
            if (full) syncer.resetSyncState()
            PotoqLog.i(MediaLog.SYNC) { "diag: sync now full=$full" }
            syncer.sync(whileVisible = false)
        }
        val stats = withTimeoutOrNull(WAIT_MS) { syncer.lastStats.first { it != null && it !== before } }
            ?: return "ok started full=$full (still running, watch Potoq/Sync)"
        return "ok full=$full ${stats.durationMs}ms read=${stats.rowsRead} added=${stats.added} changed=${stats.modified}" +
            " removed=${stats.removed} relinked=${stats.relinked} total=${stats.total}"
    }

    private companion object {
        const val WAIT_MS = 8_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
interface MediaDiagModule {
    @Binds @IntoSet fun sync(impl: SyncCommand): DiagCommand
}

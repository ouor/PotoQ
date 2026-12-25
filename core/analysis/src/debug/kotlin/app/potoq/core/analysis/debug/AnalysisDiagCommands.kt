package app.potoq.core.analysis.debug

import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.engine.AnalysisEngine
import app.potoq.core.analysis.engine.RoomAnalysisLedger
import app.potoq.core.analysis.run.AnalysisController
import app.potoq.core.common.diag.DiagArgs
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * 디버그 전용 분석 명령(ADR-0012 13.3).
 *   analysis status
 *   analysis start [--when-charging]   (기본: 지금 전부 = ALL_NOW)
 *   analysis stop                      (PAUSED)
 *   analysis reindex N [--stage embed|quality|ocr|classify]
 * 배치 진행은 logcat `Potoq/Analysis`(코어 A·C 로그 지점).
 */
class AnalysisCommand @Inject constructor(
    private val controller: AnalysisController,
    private val ledger: RoomAnalysisLedger,
) : DiagCommand {
    override val name = "analysis"
    override val usage = "analysis status | start [--when-charging] | stop | reindex N [--stage embed|quality|ocr|classify]"

    override suspend fun run(args: List<String>): String = when (args.firstOrNull() ?: "status") {
        "status" -> "ok ${controller.status.first().line()}"
        "start" -> {
            val policy = if (DiagArgs.flag(args, "when-charging")) AnalysisPolicy.WHEN_CHARGING else AnalysisPolicy.ALL_NOW
            controller.setPolicy(policy)
            "ok policy=$policy"
        }
        "stop" -> { controller.setPolicy(AnalysisPolicy.PAUSED); "ok policy=PAUSED" }
        "reindex" -> {
            val pos = DiagArgs.positional(args.drop(1), valued = setOf("stage"))
            val n = pos.firstOrNull()?.toIntOrNull()?.takeIf { it > 0 } ?: return "err usage: $usage"
            val stage = DiagArgs.option(args, "stage")?.let { s ->
                StageId.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: return "err unknown stage '$s'"
            }
            val changed = ledger.reindexRecent(n, stage)
            controller.wakeUp()
            "ok reindex $changed photos stage=${stage?.name?.lowercase() ?: "all"} (runs under the current policy)"
        }
        else -> "err usage: $usage"
    }
}

/** `state analysis`: 진행 상태와 단계 버전. */
class AnalysisStateSection @Inject constructor(
    private val controller: AnalysisController,
    private val engine: AnalysisEngine,
) : DiagStateSection {
    override val title = "analysis"

    override suspend fun lines(): List<String> {
        val (embed, ocr) = controller.featureCoverage.first()
        return listOf(
            controller.status.first().line(),
            "coverage embed=${embed.analyzed}/${embed.total} ocr=${ocr.analyzed}/${ocr.total}",
            "versions embed=${engine.embedVersion} ocr=${engine.ocrVersion} modelInstalled=${controller.modelInstalled.first()}",
        )
    }
}

private fun AnalysisStatus.line() =
    "state=$state $analyzed/$total step=${step ?: "-"} pause=${pauseReason ?: "-"} backend=$backend charging=$charging " +
        "eta=${etaMs?.let { "${it / 1000}s" } ?: "-"} policy=$policy"

@Module
@InstallIn(SingletonComponent::class)
abstract class AnalysisDiagModule {
    @Binds @IntoSet abstract fun analysis(c: AnalysisCommand): DiagCommand

    @Binds @IntoSet abstract fun state(s: AnalysisStateSection): DiagStateSection
}

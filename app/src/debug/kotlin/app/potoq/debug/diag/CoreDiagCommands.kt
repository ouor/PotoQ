package app.potoq.debug.diag

import android.content.Context
import android.content.pm.PackageManager
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.testing.fake.AccessScenario
import app.potoq.core.testing.fake.AnalysisScenario
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.FakeScenarioStore
import app.potoq.core.testing.fake.LibrarySize
import app.potoq.core.testing.fake.ModelScenario
import app.potoq.di.BindingSelector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Provider

private const val TAG = "Diag"

/** 디버그 진단 설정(로그 수준). 앱을 다시 시작해도 남는다. */
object DiagPrefs {
    private const val PREFS = "potoq_diag"
    private const val KEY_LEVEL = "log_level"

    fun level(context: Context): PotoqLog.Priority =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LEVEL, null)
            ?.let { runCatching { PotoqLog.Priority.valueOf(it) }.getOrNull() } ?: PotoqLog.Priority.DEBUG

    fun setLevel(context: Context, level: PotoqLog.Priority) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LEVEL, level.name).apply()
    }
}

/** `usage dump [n] | stats | clear`. */
class UsageCommand @Inject constructor(private val db: DiagDb) : DiagCommand {
    override val name = "usage"
    override val usage = "usage dump [n=200] | stats | clear  — 사용 기록(diag.db), 출력은 logcat"

    override suspend fun run(args: List<String>): String = when (args.firstOrNull() ?: "stats") {
        "dump" -> {
            val n = args.getOrNull(1)?.toIntOrNull()?.coerceIn(1, DiagDb.MAX_ROWS) ?: 200
            val rows = db.recent(n)
            rows.forEach { r ->
                PotoqLog.i(TAG) {
                    buildString {
                        append("usage ").append(Instant.ofEpochMilli(r.ts)).append(' ').append(r.kind).append(' ').append(r.name)
                        r.count?.let { append(" n=").append(it) }
                        r.ms?.let { append(" ms=").append(it) }
                        r.detail?.let { append(" | ").append(it) }
                    }
                }
            }
            "ok dumped ${rows.size} rows"
        }
        "stats" -> {
            val (total, stats) = db.stats()
            stats.forEach { s -> PotoqLog.i(TAG) { "usage-stat ${s.kind} ${s.name} n=${s.n}" + (s.medianMs?.let { " p50=${it}ms max=${s.maxMs}ms" } ?: "") } }
            "ok $total rows, ${stats.size} groups"
        }
        "clear" -> "ok cleared ${db.clear()} rows"
        else -> "err usage: $usage"
    }
}

/** `state`: 모든 [DiagStateSection] 을 logcat 에. */
class StateCommand @Inject constructor(
    private val sections: Provider<Set<@JvmSuppressWildcards DiagStateSection>>,
) : DiagCommand {
    override val name = "state"
    override val usage = "state [title]  — 각 담당의 상태 줄, 출력은 logcat"

    override suspend fun run(args: List<String>): String {
        val filter = args.firstOrNull()
        val chosen = sections.get().sortedBy { it.title }.filter { filter == null || it.title == filter }
        if (chosen.isEmpty()) return "err no section ${filter.orEmpty()} (have: ${sections.get().map { it.title }.sorted().joinToString(" ")})"
        var n = 0
        for (s in chosen) {
            val lines = runCatching { s.lines() }.getOrElse { listOf("err ${it.javaClass.simpleName}") }
            lines.forEach { l -> n++; PotoqLog.i(TAG) { "[${s.title}] $l" } }
        }
        return "ok ${chosen.size} sections, $n lines"
    }
}

/** `log level [d|i|w|e]`: 실행 중 수준을 바꾸고 다음 시작에도 남긴다. */
class LogCommand @Inject constructor(@ApplicationContext private val context: Context) : DiagCommand {
    override val name = "log"
    override val usage = "log level [d|i|w|e]  — PotoqLog 수준(바로 적용, 다음 시작에도 유지)"

    override suspend fun run(args: List<String>): String {
        if (args.firstOrNull() != "level") return "err usage: $usage"
        val want = args.getOrNull(1) ?: return "ok level=${PotoqLog.level.name.first().lowercase()}"
        val level = when (want.lowercase()) {
            "d", "debug" -> PotoqLog.Priority.DEBUG
            "i", "info" -> PotoqLog.Priority.INFO
            "w", "warn" -> PotoqLog.Priority.WARN
            "e", "error" -> PotoqLog.Priority.ERROR
            else -> return "err level must be d|i|w|e"
        }
        PotoqLog.level = level
        DiagPrefs.setLevel(context, level)
        return "ok level=${want.first().lowercase()}"
    }
}

/**
 * `fake show | on | off | reset | set key=value…`. on/off 는 가짜/실제 바인딩 선택(앱을 다시 시작해야 적용),
 * set 은 가짜 데이터 상황(바로 적용, 프로세스가 끝나면 기본값).
 */
class FakeCommand @Inject constructor(
    private val selector: BindingSelector,
    private val store: FakeScenarioStore,
) : DiagCommand {
    override val name = "fake"
    override val usage = "fake show | on | off | reset | set library=EMPTY|SMALL|MEDIUM|LARGE.. access=NONE|PARTIAL|FULL model=.. analysis=.. latency=ms confirm=bool failWrites=bool"

    override suspend fun run(args: List<String>): String = when (args.firstOrNull() ?: "show") {
        "show" -> {
            selector.snapshot().forEach { c -> PotoqLog.i(TAG) { "binding ${c.name} ${if (c.usingFake) "fake" else "real"}" } }
            "ok preferFakes=${selector.preferFakes} ${describe(store.current)}"
        }
        "on", "off" -> {
            selector.setPreferFakes(args[0] == "on")
            "ok preferFakes=${args[0] == "on"} (restart the app to apply: am force-stop com.ouor.potoq.debug)"
        }
        "reset" -> { store.set(FakeScenario()); "ok ${describe(store.current)}" }
        "set" -> {
            var s = store.current
            for (kv in args.drop(1)) {
                val key = kv.substringBefore('=')
                val v = kv.substringAfter('=', "")
                s = runCatching {
                    when (key) {
                        "library" -> s.copy(library = LibrarySize.valueOf(v.uppercase()))
                        "access" -> s.copy(access = AccessScenario.valueOf(v.uppercase()))
                        "model" -> s.copy(model = ModelScenario.valueOf(v.uppercase()))
                        "analysis" -> s.copy(analysis = AnalysisScenario.valueOf(v.uppercase()))
                        "latency" -> s.copy(latencyMs = v.toLong())
                        "confirm" -> s.copy(requireSystemConfirmation = v.toBooleanStrict())
                        "failWrites" -> s.copy(failWrites = v.toBooleanStrict())
                        else -> return "err unknown key '$key'"
                    }
                }.getOrElse { return "err bad value $kv" }
            }
            store.set(s)
            "ok ${describe(s)}"
        }
        else -> "err usage: $usage"
    }

    private fun describe(s: FakeScenario) =
        "library=${s.library} access=${s.access} model=${s.model} analysis=${s.analysis} latency=${s.latencyMs} confirm=${s.requireSystemConfirmation} failWrites=${s.failWrites}"
}

/** `state` 의 앱 단락: 버전, 변형, 로그 수준, 가짜 선택, 사용 기록 행 수. */
class AppStateSection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val selector: BindingSelector,
    private val db: DiagDb,
) : DiagStateSection {
    override val title = "app"

    override suspend fun lines(): List<String> {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        return listOf(
            "package=${context.packageName} version=${info.versionName} (${info.longVersionCode})",
            "log level=${PotoqLog.level} preferFakes=${selector.preferFakes}",
            "usage rows=${db.count()} (max ${DiagDb.MAX_ROWS}, ${DiagDb.MAX_AGE_MS / 86_400_000} days)",
        )
    }
}


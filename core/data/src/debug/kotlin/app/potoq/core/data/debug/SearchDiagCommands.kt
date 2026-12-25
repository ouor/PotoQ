package app.potoq.core.data.debug

import app.potoq.core.common.diag.DiagArgs
import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.data.search.SearchCore
import app.potoq.core.data.similar.RealSimilarRepository
import app.potoq.core.model.SearchQuery
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `search "<질의>" [--k 20]` (ADR-0012, ARCHITECTURE 13.3): 앱 찾기와 같은 계산(글자 + 의미 → 결합·접기).
 * logcat `Potoq/Diag` 에 순위마다 id·점수·일치 종류·첫 화면/접힘·날짜 열쇠. 경로·파일명·OCR 글자는 내지 않는다.
 */
class SearchCommand @Inject constructor(private val core: SearchCore) : DiagCommand {
    override val name = "search"
    override val usage = "search \"<q>\" [--k 20]  — 순위 id·점수·일치 종류·단계별 시간(Potoq/Diag)"

    override suspend fun run(args: List<String>): String {
        val text = DiagArgs.positional(args, setOf("k")).joinToString(" ").trim()
        if (text.isEmpty()) return "err usage: $usage"
        val k = DiagArgs.option(args, "k")?.toIntOrNull()?.coerceIn(1, 500) ?: 20
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val q = SearchQuery(text)
                val t0 = System.nanoTime()
                val allow = core.allowed(q).associateBy { it.mediaId }
                val t1 = System.nanoTime()
                val textHits = core.textCandidates(q.text, q, allow)
                val t2 = System.nanoTime()
                val sem = core.semanticCandidates(q.text, allow)
                val t3 = System.nanoTime()
                val r = core.rank(q, textHits + sem.orEmpty(), conditionOnly = false)
                val t4 = System.nanoTime()
                val shown = r.groups.flatMap { it.hits }
                val all = (shown.map { it to true } + r.others.map { it to false }).sortedByDescending { it.first.score }
                PotoqLog.i(TAG) { "search \"$text\": ${all.size} ranked, showing top $k" }
                all.take(k).forEachIndexed { i, (h, onScreen) ->
                    PotoqLog.i(TAG) {
                        "#${i + 1} id=${h.c.mediaId} score=${"%.4f".format(h.score)} cos=${h.c.cosine?.let { "%.4f".format(it) } ?: "-"} " +
                            "text=${"%.2f".format(h.c.textScore)} kinds=${h.c.matched.joinToString("+").ifEmpty { "-" }} " +
                            "${if (onScreen) "shown" else "folded"} day=${h.c.dayKey}"
                    }
                }
                "ok shown=${shown.size} folded=${r.others.size} top=${all.firstOrNull()?.first?.score?.let { "%.3f".format(it) } ?: "-"} " +
                    "semantic=${if (sem == null) "off" else sem.size} allow=${allow.size} " +
                    "ms(allow ${ms(t0, t1)} text ${ms(t1, t2)} semantic ${ms(t2, t3)} rank ${ms(t3, t4)})"
            }
        } ?: "err timeout ${TIMEOUT_MS}ms (model still opening? retry)"
    }
}

/** `similar <id> [--k 20]`: 비슷한 사진 화면과 같은 계산. 원본 후보·같은 날·다른 날 순으로 id·코사인. */
class SimilarCommand @Inject constructor(
    private val core: SearchCore,
    private val similar: RealSimilarRepository,
) : DiagCommand {
    override val name = "similar"
    override val usage = "similar <id> [--k 20]  — 비슷한 사진 순위 id·코사인(Potoq/Diag)"

    override suspend fun run(args: List<String>): String {
        val id = DiagArgs.positional(args, setOf("k")).firstOrNull()?.toLongOrNull() ?: return "err usage: $usage"
        val k = DiagArgs.option(args, "k")?.toIntOrNull()?.coerceIn(1, 500) ?: 20
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val item = core.items(listOf(id))[id] ?: return@withContext "err no media $id"
                val t0 = System.nanoTime()
                val r = similar.similarTo(listOf(item.ref))
                val took = ms(t0, System.nanoTime())
                if (!r.available) return@withContext "err no vector for $id (not analyzed yet?)"
                val rows = r.originals.map { "original" to (it.item.ref.id to it.score) } +
                    r.sameDay.map { "sameDay" to (it.item.ref.id to it.score) } +
                    r.otherDays.flatMap { d -> d.hits.map { "day ${d.dayKey}" to (it.item.ref.id to it.score) } }
                PotoqLog.i(TAG) { "similar $id: ${rows.size} hits, showing $k" }
                rows.take(k).forEachIndexed { i, (where, hit) ->
                    PotoqLog.i(TAG) { "#${i + 1} id=${hit.first} cos=${"%.4f".format(hit.second)} $where" }
                }
                "ok originals=${r.originals.size} sameDay=${r.sameDay.size} otherDays=${r.otherDays.sumOf { it.hits.size }}/${r.otherDays.size}d " +
                    "best=${rows.maxOfOrNull { it.second.second }?.let { "%.3f".format(it) } ?: "-"} ${took}ms"
            }
        } ?: "err timeout ${TIMEOUT_MS}ms"
    }
}

private const val TAG = "Diag"
private const val TIMEOUT_MS = 8_500L

private fun ms(a: Long, b: Long) = (b - a) / 1_000_000

@Module
@InstallIn(SingletonComponent::class)
abstract class SearchDiagModule {
    @Binds @IntoSet abstract fun search(c: SearchCommand): DiagCommand

    @Binds @IntoSet abstract fun similar(c: SimilarCommand): DiagCommand
}

package app.potoq.core.index.rank

import app.potoq.core.model.MatchKind
import app.potoq.core.model.TextSnippet

/** 한 사진의 후보 근거. 의미([cosine]), 글자(OCR·메모·파일명). */
data class Candidate(
    val mediaId: Long,
    val dayKey: Int,
    val sortKey: Long,
    val cosine: Float? = null,
    val textScore: Float = 0f,
    val matched: Set<MatchKind> = emptySet(),
    val snippet: TextSnippet? = null,
)

data class RankedHit(val c: Candidate, val score: Float)

data class RankedGroup(val dayKey: Int, val hits: List<RankedHit>, val best: Float)

data class Ranked(val groups: List<RankedGroup>, val others: List<RankedHit>)

/**
 * 결합·접기·날짜 묶음(ARCHITECTURE 2.5 5~7단계). 같은 사진의 근거는 [merge] 로 합친다.
 * 순수 함수라 PC(QA)에서 같은 코드로 순위를 재현한다.
 */
class SearchRanker(private val config: RankingConfig = RankingConfig.DEFAULT) {

    fun score(c: Candidate): Float = maxOf(c.cosine?.let(config::probability) ?: 0f, c.textScore)

    /** 글자 일치 → 가산값. */
    fun textBoost(contiguous: Boolean, ratio: Float, memo: Boolean): Float = when {
        memo && contiguous -> config.memoBoost
        contiguous -> config.contiguousBoost
        ratio >= config.minPartialRatio -> config.partialBoost * ratio
        else -> 0f
    }

    fun merge(a: Candidate, b: Candidate): Candidate = a.copy(
        cosine = listOfNotNull(a.cosine, b.cosine).maxOrNull(),
        textScore = maxOf(a.textScore, b.textScore),
        matched = a.matched + b.matched,
        snippet = a.snippet ?: b.snippet,
    )

    /**
     * @param byDate true 면 날짜순(S-04 정렬 바꾸기): 접지 않고 날짜 내림차순 묶음.
     * @param conditionOnly 검색어 없이 조건만: 모두 score 1, 날짜순.
     */
    fun rank(candidates: Collection<Candidate>, byDate: Boolean, conditionOnly: Boolean = false): Ranked {
        val hits = candidates.map { RankedHit(it, if (conditionOnly) 1f else score(it)) }
        if (byDate || conditionOnly) {
            val kept = hits.filter { conditionOnly || it.score >= config.foldBelow }
            return Ranked(groupBy(kept, byScore = false), emptyList())
        }
        val (main, rest) = hits.partition { it.score >= config.foldBelow }
        return Ranked(
            groupBy(main, byScore = true),
            rest.sortedWith(compareByDescending<RankedHit> { it.score }.thenByDescending { it.c.sortKey }),
        )
    }

    private fun groupBy(hits: List<RankedHit>, byScore: Boolean): List<RankedGroup> {
        val groups = hits.groupBy { it.c.dayKey }.map { (day, hs) ->
            val sorted = if (byScore) {
                hs.sortedWith(compareByDescending<RankedHit> { it.score }.thenByDescending { it.c.sortKey })
            } else {
                hs.sortedByDescending { it.c.sortKey }
            }
            RankedGroup(day, sorted, sorted.maxOf { it.score })
        }
        return if (byScore) {
            groups.sortedWith(compareByDescending<RankedGroup> { it.best }.thenByDescending { it.dayKey })
        } else {
            groups.sortedByDescending { it.dayKey }
        }
    }
}

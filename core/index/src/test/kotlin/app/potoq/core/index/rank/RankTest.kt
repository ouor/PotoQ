package app.potoq.core.index.rank

import app.potoq.core.model.MatchKind
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RankTest {
    private val cfg = RankingConfig()
    private val ranker = SearchRanker(cfg)

    @Test fun sigmoidMatchesSpike() {
        // σ(112.669·cos − 16.7717): cos 0.154 → 0.641, cos 0.10 → 0.004
        assertThat(cfg.probability(0.154f)).isWithin(0.001f).of(0.6409f)
        assertThat(cfg.probability(0.10f)).isWithin(0.002f).of(0.004f)
        assertThat(cfg.probability(cfg.cosineAt(0.05f))).isWithin(1e-4f).of(0.05f)
    }

    @Test fun combineFoldAndGroup() {
        val c = listOf(
            Candidate(1, 20261201, 3, cosine = 0.16f),
            Candidate(2, 20261201, 2, cosine = 0.12f), // p≈0.03 → 그 밖의 결과
            Candidate(3, 20261115, 1, cosine = 0.05f, textScore = 0.9f, matched = setOf(MatchKind.OCR_TEXT)),
            Candidate(4, 20261110, 1, cosine = 0.18f),
        )
        val r = ranker.rank(c, byDate = false)
        assertThat(r.groups.map { it.dayKey }).containsExactly(20261110, 20261115, 20261201).inOrder()
        assertThat(r.others.map { it.c.mediaId }).containsExactly(2L)
        val byDate = ranker.rank(c, byDate = true)
        assertThat(byDate.groups.map { it.dayKey }).containsExactly(20261201, 20261115, 20261110).inOrder()
        assertThat(byDate.others).isEmpty()
    }

    @Test fun textBoost() {
        assertThat(ranker.textBoost(true, 1f, memo = false)).isEqualTo(0.9f)
        assertThat(ranker.textBoost(false, 0.4f, memo = false)).isEqualTo(0f)
        assertThat(ranker.textBoost(false, 0.5f, memo = false)).isWithin(1e-6f).of(0.3f)
    }

    @Test fun similarSplit() {
        val basis = SimilarBasis(20261201, 1000, 750, 200_000, 0x0FL)
        val cands = listOf(
            SimilarCandidate(10, 0.97f, 20261101, 1, 4000, 3000, 3_000_000, 0x0FL), // 원본(16배)
            SimilarCandidate(11, 0.90f, 20261201, 2, 1000, 750, 200_000, 0x0FL),
            SimilarCandidate(12, 0.85f, 20261102, 3, 1000, 750, 200_000, 0x0L),
            SimilarCandidate(13, 0.50f, 20261102, 3, 1000, 750, 200_000, 0x0L), // 버림
        )
        val s = SimilarRanker().split(basis, cands)
        assertThat(s.originals.single().first.mediaId).isEqualTo(10L)
        assertThat(s.originals.single().second.first).isWithin(1e-3f).of(16f)
        assertThat(s.sameDay.map { it.mediaId }).containsExactly(11L)
        assertThat(s.otherDays.single().second.map { it.mediaId }).containsExactly(12L)
    }
}

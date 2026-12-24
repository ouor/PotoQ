package app.potoq.core.index.group

import app.potoq.core.index.quality.ImageQuality

/** 묶음 계산 입력 한 장(DB media + media_features + 벡터 slot 에서 모은 값). */
data class GroupItem(
    val mediaId: Long,
    val sortKey: Long,
    val dayKey: Int,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dHash: Long?,
    val sharpness: Float?,
)

data class Group(val members: List<GroupItem>, val best: GroupItem, val scores: Map<Long, Float>)

/**
 * 정리 묶음 규칙(ARCHITECTURE 2.5 "정리용 묶음"). 상수는 QA 로 조정한다.
 * - 비슷한 컷: 시간순 이웃이 Δt ≤ [burstGapMs] 이고 cos ≥ [burstCosine] 이면 같은 묶음(연쇄). 2장 이상.
 * - 중복: cos ≥ [dupCosine] 그리고 dHash 해밍 ≤ [dupHamming] (두 조건 모두 필수, 오탐 1% 목표).
 * - 추천: 비슷한 컷 = 선명도 최대 → 화소 → 용량. 중복 = 화소 최대 → 용량 최대 → 오래된 것.
 */
data class GroupingConfig(
    val burstGapMs: Long = 3 * 60_000L,
    val burstCosine: Float = 0.90f,
    val dupCosine: Float = 0.97f,
    val dupHamming: Int = 6,
)

class CleanupGrouping(private val config: GroupingConfig = GroupingConfig()) {

    /** [items] 는 한 날(또는 연속 구간). [cosine] 은 두 사진 벡터 코사인(동영상·벡터 없음은 null). */
    fun bursts(items: List<GroupItem>, cosine: (Long, Long) -> Float?): List<Group> {
        val sorted = items.sortedBy { it.sortKey }
        val out = ArrayList<Group>()
        var run = ArrayList<GroupItem>()
        val scores = HashMap<Long, Float>()
        fun flush() {
            if (run.size >= 2) out += Group(run.toList(), bestOfBurst(run), run.associate { it.mediaId to (scores[it.mediaId] ?: 1f) })
            run = ArrayList()
            scores.clear()
        }
        for (it in sorted) {
            val prev = run.lastOrNull()
            val c = prev?.let { p -> if (it.sortKey - p.sortKey <= config.burstGapMs) cosine(p.mediaId, it.mediaId) else null }
            if (prev != null && c != null && c >= config.burstCosine) {
                scores[it.mediaId] = c
                if (run.size == 1) scores[prev.mediaId] = c
                run += it
            } else {
                flush()
                run += it
            }
        }
        flush()
        return out
    }

    fun isDuplicate(a: GroupItem, b: GroupItem, cos: Float): Boolean {
        val ha = a.dHash ?: return false
        val hb = b.dHash ?: return false
        return cos >= config.dupCosine && ImageQuality.hamming(ha, hb) <= config.dupHamming
    }

    /** 중복 쌍 → 연결 요소(합집합-찾기) 묶음. [pairs] = (a, b, cos). */
    fun duplicates(items: Map<Long, GroupItem>, pairs: List<Triple<Long, Long, Float>>): List<Group> {
        val parent = HashMap<Long, Long>()
        fun find(x: Long): Long {
            var r = x
            while (parent[r] != null && parent[r] != r) r = parent.getValue(r)
            parent[x] = r
            return r
        }
        val best = HashMap<Long, Float>()
        for ((a, b, c) in pairs) {
            val ia = items[a] ?: continue
            val ib = items[b] ?: continue
            if (!isDuplicate(ia, ib, c)) continue
            parent.putIfAbsent(a, a)
            parent.putIfAbsent(b, b)
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[ra] = rb
            best[a] = maxOf(best[a] ?: 0f, c)
            best[b] = maxOf(best[b] ?: 0f, c)
        }
        return parent.keys.groupBy(::find).values.filter { it.size >= 2 }.map { ids ->
            val members = ids.mapNotNull(items::get).sortedBy { it.sortKey }
            Group(members, bestOfDuplicates(members), ids.associateWith { best[it] ?: 1f })
        }
    }

    private fun bestOfBurst(g: List<GroupItem>) = g.maxWith(
        compareBy<GroupItem> { it.sharpness ?: 0f }.thenBy { it.width.toLong() * it.height }.thenBy { it.sizeBytes },
    )

    private fun bestOfDuplicates(g: List<GroupItem>) = g.maxWith(
        compareBy<GroupItem> { it.width.toLong() * it.height }.thenBy { it.sizeBytes }.thenByDescending { it.sortKey },
    )
}

package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.database.index.GroupingRow
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.SimilarGroupEntity
import app.potoq.core.database.index.SimilarMemberEntity
import app.potoq.core.index.group.CleanupGrouping
import app.potoq.core.index.group.Group
import app.potoq.core.index.group.GroupItem
import app.potoq.core.index.group.GroupingConfig
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.ml.util.Vectors
import javax.inject.Inject

/**
 * 배치 뒤 정리 묶음 갱신(ARCHITECTURE 2.5 "정리용 묶음").
 * - 비슷한 컷: 바뀐 날짜만 지우고 다시 만든다(같은 날 안의 시간순 연쇄).
 * - 중복: 날짜를 넘나든다. 씨앗 = 이번에 새로 벡터가 생긴 사진([EmbedJournal]) + 그 사진이 든 기존 중복 묶음 구성원.
 *   씨앗 벡터들을 한 번에 검색(cos ≥ 0.97, 보이는 사진 비트셋 한 번)해 짝을 모으고, 씨앗이 든 기존 묶음을 지운 뒤 새 묶음으로 바꾼다(리뷰 M8).
 */
class CleanupGroupsStage @Inject constructor(
    private val dao: IndexDao,
    private val index: VectorIndex,
    private val journal: EmbedJournal,
) : PostBatchStage {
    override val name = "cleanup-groups"
    private val config = GroupingConfig()
    private val grouping = CleanupGrouping(config)

    override suspend fun afterBatch(changedDayKeys: Set<Int>) {
        if (changedDayKeys.isEmpty()) return
        val days = changedDayKeys.toList()
        val rows = days.chunked(500).flatMap { dao.groupingRowsByDay(it) }
        val vecs = index.firstVectors(rows.map { it.mediaId })
        val items = rows.filter { it.mediaId in vecs }.map(::item)

        val bursts = items.groupBy { it.dayKey }.values.flatMap { day ->
            grouping.bursts(day) { a, b -> cos(vecs, a, b) }
        }
        dao.replaceGroups(IndexDao.GROUP_BURST, days, bursts.map { entity(IndexDao.GROUP_BURST, it) })

        // 중복
        val seedIds = journal.drain().toMutableSet()
        if (seedIds.isEmpty()) return
        val old = seedIds.toList().chunked(900).flatMap { dao.groupIdsContaining(IndexDao.GROUP_DUPLICATE, it) }.distinct()
        if (old.isNotEmpty()) seedIds += old.chunked(900).flatMap { dao.memberIdsOf(it) }
        val visible = dao.visibleImageIds()
        val pairs = ArrayList<Triple<Long, Long, Float>>()
        val seedVecs = index.firstVectors(seedIds).entries.toList()
        val hits = index.searchMany(seedVecs.map { it.value }, visible, DUP_NEIGHBORS, config.dupCosine)
        seedVecs.forEachIndexed { i, (id, _) ->
            for (hit in hits[i]) {
                if (hit.mediaId != id) pairs += Triple(minOf(id, hit.mediaId), maxOf(id, hit.mediaId), hit.cosine)
            }
        }
        val pairIds = pairs.flatMap { listOf(it.first, it.second) }.toSet()
        val all = pairIds.toList().chunked(900).flatMap { dao.groupingRows(it) }.associate { it.mediaId to item(it) }
        val dups = grouping.duplicates(all, pairs.distinctBy { it.first to it.second })
        dao.replaceGroupIds(old, dups.map { entity(IndexDao.GROUP_DUPLICATE, it) })
    }

    private fun cos(vecs: Map<Long, FloatArray>, a: Long, b: Long): Float? {
        val va = vecs[a] ?: return null
        val vb = vecs[b] ?: return null
        return Vectors.dot(va, vb)
    }

    private fun item(r: GroupingRow) = GroupItem(r.mediaId, r.sortKey, r.dayKey, r.width, r.height, r.sizeBytes, r.dhash, r.sharpness)

    private fun entity(kind: Int, g: Group): Pair<SimilarGroupEntity, List<SimilarMemberEntity>> {
        val first = g.members.minOf { it.sortKey }
        val last = g.members.maxOf { it.sortKey }
        val newest = g.members.maxBy { it.sortKey }
        return SimilarGroupEntity(
            kind = kind,
            dayKey = newest.dayKey,
            startMs = first,
            endMs = last,
            bestMediaId = g.best.mediaId,
            totalBytes = g.members.sumOf { it.sizeBytes },
            count = g.members.size,
            ver = VERSION,
        ) to g.members.mapIndexed { i, m -> SimilarMemberEntity(0, m.mediaId, g.scores[m.mediaId] ?: 0f, i) }
    }

    companion object {
        const val VERSION = 1
        const val DUP_NEIGHBORS = 10
    }
}

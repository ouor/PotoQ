package app.potoq.core.data.cleanup

import app.potoq.core.data.search.indexAwareChanges

import android.os.Environment
import android.os.StatFs
import androidx.paging.PagingData
import app.potoq.core.common.time.Clock
import app.potoq.core.common.di.RealImpl
import app.potoq.core.data.search.SearchCore
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.index.PickProgressDao
import app.potoq.core.database.index.SimilarGroupEntity
import app.potoq.core.database.index.SimilarMemberEntity
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.PickProgressEntity
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.Category
import app.potoq.core.model.CleanupCard
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupMember
import app.potoq.core.model.CleanupReview
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PickProgress
import app.potoq.core.model.ReviewApplied
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 정리(O-01~O-10). 즐겨찾기·보호 사진은 처음부터 빠진다. 어떤 정리도 자동으로 실행하지 않는다.
 * 묶음(비슷한 컷·중복)은 분석 후처리(CleanupGroupsStage)가 미리 만든 `similar_group` 을 읽고,
 * 지금 정리 대상이 아닌 구성원(즐겨찾기·보호·휴지통)을 빼서 2장 미만이면 묶음을 숨긴다.
 * 0.9.2: 분석 결과로 고르는 목록(묶음·흐림·오래된 캡처)은 분석 제외 폴더 사진도 같은 방식으로 뺀다([ELIGIBLE]).
 * 큰 동영상은 분석 결과가 아니라(크기만 본다) 그대로 둔다.
 */
@Singleton
class RealCleanupRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val dao: IndexDao,
    private val queries: IndexQueryDao,
    private val picks: PickProgressDao,
    private val core: SearchCore,
    @RealImpl private val actions: MediaActions,
    private val clock: Clock,
) : CleanupRepository {

    private fun changes() = db.indexAwareChanges(WATCHED).conflate()

    override fun summary(params: CandidateParams): Flow<CleanupSummary> = changes().map {
        val cov = queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) }
        val ready = core.runtimeReady()
        // L-one-count: 카드 수·용량 = 기본 동작(검토 화면 미리 체크 그대로)이 휴지통에 보낼 사진. 확보 가능 = 그 합집합(한 장은 한 번).
        val reclaim = HashMap<Long, Long>()
        val cards = CleanupKind.entries.filter { it.isCard }.map { kind ->
            if (kind.isGrouped) {
                val gs = if (ready) groupsOf(kind) else emptyList()
                val discard = CleanupReview(kind, gs).defaultDiscard.distinctBy { it.item.ref }
                discard.forEach { reclaim[it.item.ref.id] = it.item.sizeBytes }
                CleanupCard(kind, discard.size, discard.sumOf { it.item.sizeBytes }, gs.take(4).mapNotNull { it.recommended }, ready)
            } else {
                val list = candidateRows(kind, params)
                // 큰 동영상은 미리 고르지 않는다: 확보 가능에 0.
                if (kind != CleanupKind.LARGE_VIDEO) list.forEach { (ref, bytes) -> reclaim[ref.id] = bytes }
                CleanupCard(kind, list.size, list.sumOf { it.second }, list.take(4).map { it.first }, ready || kind != CleanupKind.BLURRY)
            }
        }
        val fs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        CleanupSummary(
            reclaimableBytes = reclaim.values.sum(),
            cards = cards,
            coverage = cov,
            deviceFreeBytes = fs?.availableBytes ?: 0,
            deviceTotalBytes = fs?.totalBytes ?: 0,
        )
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun groups(kind: CleanupKind): Flow<PagingData<CleanupGroup>> {
        require(kind.isGrouped) { "$kind is not grouped" }
        return changes().map { PagingData.from(groupsOf(kind)) }.flowOn(Dispatchers.IO)
    }

    override fun review(kind: CleanupKind): Flow<CleanupReview> {
        require(kind == CleanupKind.SIMILAR_BURST || kind == CleanupKind.DUPLICATE) { "$kind has no review" }
        return changes().map { CleanupReview(kind, groupsOf(kind)) }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    override suspend fun trashReview(kind: CleanupKind, discard: Collection<MediaRef>): ReviewApplied = withContext(Dispatchers.IO) {
        require(kind == CleanupKind.SIMILAR_BURST || kind == CleanupKind.DUPLICATE) { "$kind has no review" }
        val members = groupsOf(kind).flatMap { g -> g.members.map { it.item.ref } }.toSet()
        val refs = discard.filter { it in members }.distinct()
        if (refs.isEmpty()) return@withContext ReviewApplied(ActionResult.Done, emptyList())
        picks.deleteOrphans()
        ReviewApplied(actions.trash(refs), refs)
    }

    override fun groupIds(kind: CleanupKind): Flow<List<Long>> {
        if (kind == CleanupKind.DAY_PICK) return flowOf(emptyList())
        require(kind.isGrouped) { "$kind is not grouped" }
        return changes().map { groupsOf(kind).map { it.id } }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    override fun group(id: Long): Flow<CleanupGroup?> =
        changes().map { dao.group(id)?.let { g -> build(listOf(g)).firstOrNull() } }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override fun candidates(kind: CleanupKind, params: CandidateParams): Flow<PagingData<MediaItem>> {
        require(!kind.isGrouped) { "$kind is grouped" }
        return changes().map {
            val ids = candidateRows(kind, params).map { it.first.id }
            val items = core.items(ids)
            PagingData.from(ids.mapNotNull { items[it] })
        }.flowOn(Dispatchers.IO)
    }

    override suspend fun candidateRefs(kind: CleanupKind, params: CandidateParams): List<MediaRef> = withContext(Dispatchers.IO) {
        require(!kind.isGrouped) { "$kind is grouped" }
        candidateRows(kind, params).map { it.first }
    }

    override suspend fun dayPickGroup(dayKey: Int): Long? = withContext(Dispatchers.IO) {
        val rows = dao.groupingRowsByDay(listOf(dayKey))
        val eligible = eligibleIds(rows.map { it.mediaId })
        val list = rows.filter { it.mediaId in eligible }.sortedBy { it.sortKey }
        if (list.size < 2) {
            dao.dayGroup(dayKey)?.let { dao.deleteGroupIds(listOf(it.id)) }
            return@withContext null
        }
        val best = list.maxWith(compareBy({ it.sharpness ?: 0f }, { it.width.toLong() * it.height }, { it.sizeBytes }))
        dao.upsertDayGroup(
            SimilarGroupEntity(
                kind = IndexDao.GROUP_DAY, dayKey = dayKey, startMs = list.first().sortKey, endMs = list.last().sortKey,
                bestMediaId = best.mediaId, totalBytes = list.sumOf { it.sizeBytes }, count = list.size, ver = 1,
            ),
            list.mapIndexed { i, r -> SimilarMemberEntity(0, r.mediaId, 0f, i) },
        )
    }

    override suspend fun pickProgress(groupId: Long): PickProgress? = withContext(Dispatchers.IO) {
        picks.get(groupId)?.let { decode(it) }
    }

    override suspend fun savePick(groupId: Long, progress: PickProgress) = withContext(Dispatchers.IO) {
        picks.upsert(PickProgressEntity(groupId, progress.cursor, encode(progress), clock.nowMs()))
    }

    override suspend fun apply(groupId: Long, keep: Set<MediaRef>): ActionResult = withContext(Dispatchers.IO) {
        val g = dao.group(groupId)?.let { build(listOf(it)).firstOrNull() } ?: return@withContext ActionResult.Failed(FailReason.NOT_FOUND)
        val discard = g.members.map { it.item.ref }.filterNot { it in keep }
        if (discard.isEmpty()) return@withContext ActionResult.Done
        // 진행 기록은 실제로 지운 뒤에만 버린다(시스템 확인을 거절하면 고른 것이 남아 있게). 확인을 거쳐 지운 묶음의 기록은
        // 묶음이 다시 만들어져 사라진 뒤 다음 apply 때 deleteOrphans 가 치운다.
        picks.deleteOrphans()
        actions.trash(discard).also { if (it == ActionResult.Done) picks.delete(groupId) }
    }

    // ---- 내부 ----

    private suspend fun groupsOf(kind: CleanupKind): List<CleanupGroup> {
        val code = if (kind == CleanupKind.SIMILAR_BURST) IndexDao.GROUP_BURST else IndexDao.GROUP_DUPLICATE
        return build(dao.groupsOfKind(code))
    }

    /** 묶음 행 → 화면 모델. 지금 대상이 아닌 구성원을 빼고 2장 미만이면 버린다. */
    private suspend fun build(groups: List<SimilarGroupEntity>): List<CleanupGroup> {
        if (groups.isEmpty()) return emptyList()
        val members = groups.map { it.id }.chunked(900).flatMap { dao.membersOf(it) }.groupBy { it.groupId }
        val allIds = members.values.flatten().map { it.mediaId }.distinct()
        val eligible = eligibleIds(allIds)
        val items = core.items(eligible)
        val feats = allIds.chunked(900).flatMap { dao.features(it) }.associateBy { it.mediaId }
        val inUser = inUserAlbum(eligible)
        return groups.mapNotNull { g ->
            val ms = members[g.id].orEmpty().filter { it.mediaId in eligible }.mapNotNull { m -> items[m.mediaId] }
            if (ms.size < 2) return@mapNotNull null
            val best = ms.firstOrNull { it.ref.id == g.bestMediaId }?.ref?.id
                ?: ms.maxBy { feats[it.ref.id]?.sharpness ?: 0f }.ref.id
            CleanupGroup(
                id = g.id,
                kind = when (g.kind) {
                    IndexDao.GROUP_DUPLICATE -> CleanupKind.DUPLICATE
                    IndexDao.GROUP_DAY -> CleanupKind.DAY_PICK
                    else -> CleanupKind.SIMILAR_BURST
                },
                startMs = ms.minOf { it.takenAt },
                endMs = ms.maxOf { it.takenAt },
                members = ms.map { CleanupMember(it, feats[it.ref.id]?.sharpness, it.ref.id == best, it.ref.id in inUser) },
                totalBytes = ms.sumOf { it.sizeBytes },
            )
        }
    }

    /** 정리 대상 조건: 보이고, 즐겨찾기 아님, 보호 아님(O-01), 분석 제외 폴더 아님(0.9.2). */
    private suspend fun eligibleIds(ids: Collection<Long>): Set<Long> = ids.chunked(900).flatMap { chunk ->
        queries.keys(rawQuery("SELECT m.id AS media_id, m.day_key, m.sort_key FROM media m WHERE m.id IN (${chunk.joinToString(",")}) AND $ELIGIBLE", emptyList()))
            .map { it.mediaId }
    }.toSet()

    private suspend fun inUserAlbum(ids: Collection<Long>): Set<Long> = ids.chunked(900).flatMap { chunk ->
        queries.keys(rawQuery(
            "SELECT DISTINCT ai.media_id, 0 AS day_key, 0 AS sort_key FROM album_item ai JOIN album a ON a.id = ai.album_id " +
                "WHERE a.type = 1 AND ai.media_id IN (${chunk.joinToString(",")})", emptyList(),
        )).map { it.mediaId }
    }.toSet()

    /** 후보 목록(ref, 용량). 순서: 큰 동영상은 용량순, 나머지는 최근순. */
    private suspend fun candidateRows(kind: CleanupKind, params: CandidateParams): List<Pair<MediaRef, Long>> {
        val (cond, order) = when (kind) {
            CleanupKind.BLURRY ->
                "m.media_type = ${MediaTypes.IMAGE} AND m.source != ${SourceCodes.SCREENSHOT} AND EXISTS(SELECT 1 FROM media_features f WHERE f.media_id = m.id " +
                    "AND (f.sharpness < $BLUR_SHARPNESS OR f.luma_mean < $DARK_LUMA OR f.luma_std < $FLAT_LUMA_STD))" to MediaFilterSql.ORDER
            CleanupKind.OLD_CAPTURE -> {
                val cutoff = clock.nowMs() - params.olderThanDays * DAY_MS
                "m.sort_key < $cutoff AND (${MediaFilterSql.category(Category.SHOPPING_CAPTURE)} OR ${MediaFilterSql.category(Category.OTHER_SCREENSHOT)})" to
                    MediaFilterSql.ORDER
            }
            CleanupKind.LARGE_VIDEO -> "m.media_type = ${MediaTypes.VIDEO} AND m.size_bytes > $LARGE_VIDEO_BYTES" to "m.size_bytes DESC, m.id DESC"
            else -> throw IllegalArgumentException("$kind is grouped")
        }
        val eligible = if (kind == CleanupKind.LARGE_VIDEO) ELIGIBLE_ANY_FOLDER else ELIGIBLE
        return queries.sizes(rawQuery(
            "SELECT m.id AS media_id, COALESCE(m.size_bytes, 0) AS size_bytes, m.media_type FROM media m WHERE $eligible AND $cond ORDER BY $order",
            emptyList(),
        )).map { MediaRef(it.mediaId, if (kind == CleanupKind.LARGE_VIDEO) MediaKind.VIDEO else MediaKind.IMAGE) to it.sizeBytes }
    }

    private fun encode(p: PickProgress) = JSONObject()
        .put("keep", JSONArray(p.keep.map { ref(it) }))
        .put("discard", JSONArray(p.discard.map { ref(it) }))
        .toString()

    private fun ref(r: MediaRef) = (if (r.kind == MediaKind.VIDEO) "v" else "i") + r.id

    private fun parseRef(s: String) = MediaRef(s.drop(1).toLong(), if (s[0] == 'v') MediaKind.VIDEO else MediaKind.IMAGE)

    private fun decode(e: PickProgressEntity): PickProgress {
        val o = e.decisionsJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        fun set(name: String) = o?.optJSONArray(name)?.let { a -> (0 until a.length()).map { parseRef(a.getString(it)) }.toSet() }.orEmpty()
        return PickProgress(e.cursor, set("keep"), set("discard"))
    }

    companion object {
        /**
         * 정리 화면이 읽는 테이블: 결과 행([MediaFilterSql.ROW_TABLES]) + 대상 조건(보호 = 폴더·앨범·분류 표, [MediaFilterSql.CATEGORY_TABLES])
         * + 내 앨범 표시 + 묶음·품질·분석 범위.
         */
        private val WATCHED = MediaFilterSql.ROW_TABLES + MediaFilterSql.CATEGORY_TABLES + setOf("folder_attr", "album", "album_item") +
            setOf("media_features", "similar_group", "similar_member", "vector_slot")
        /** 분석 결과를 쓰지 않는 목록(큰 동영상): 보이고, 즐겨찾기·보호 아님. */
        private val ELIGIBLE_ANY_FOLDER = "${MediaFilterSql.VISIBLE} AND m.is_favorite = 0 AND NOT ${MediaFilterSql.PROTECTED}"

        /** 분석 결과로 고르는 목록·묶음: 위 + 분석 제외 폴더 아님(숨김, 결과는 남아 있다). */
        private val ELIGIBLE = "$ELIGIBLE_ANY_FOLDER AND ${MediaFilterSql.ANALYZED_FOLDER}"
        const val DAY_MS = 86_400_000L
        const val LARGE_VIDEO_BYTES = 100_000_000L

        /** 흐림: 512 px 회색 라플라시안 분산(0..1 밝기). OpenCV 관례 100(0..255) ≈ 0.0015. QA 로 조정. */
        const val BLUR_SHARPNESS = 0.0015f

        /** 실수 사진: 거의 검은 화면, 또는 거의 한 색(주머니·렌즈 가림). */
        const val DARK_LUMA = 0.06f
        const val FLAT_LUMA_STD = 0.02f
    }
}

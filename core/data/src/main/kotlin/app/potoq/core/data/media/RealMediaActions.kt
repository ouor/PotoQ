package app.potoq.core.data.media

import android.app.PendingIntent
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.user.MediaFlagDao
import app.potoq.core.database.user.MediaFlagEntity
import app.potoq.core.database.write
import app.potoq.core.domain.MediaActions
import app.potoq.core.media.action.MediaWriteRequests
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.FailReason
import app.potoq.core.model.FlaggedPhoto
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.RawPair
import app.potoq.core.model.WarnedAlbum
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 사진을 바꾸는 동작(ADR-0006). 휴지통·복구·영구 삭제·즐겨찾기는 MediaStore 요청 → UI 가 띄움 → [complete].
 * 승인되면 시스템이 이미 바꿨으므로 미러를 바로 고쳐 화면이 즉시 바뀌게 하고(동기화 전), 이어서 증분 동기화로 맞춘다.
 * 보관은 앱 안 표시라 바로 Done.
 */
@Singleton
class RealMediaActions @Inject constructor(
    private val db: PotoqDatabase,
    private val dao: MediaDao,
    private val flags: MediaFlagDao,
    private val requests: MediaWriteRequests,
    private val syncer: MediaSyncer,
) : MediaActions {

    private val tokens = AtomicLong(1)
    private class Pending(val op: String, val count: Int, val askedAtMs: Long, val apply: suspend () -> Unit)

    private val pending = ConcurrentHashMap<Long, Pending>()

    private fun ask(op: String, refs: Collection<MediaRef>, intent: PendingIntent?, onGranted: suspend () -> Unit): ActionResult {
        if (intent == null) {
            PotoqLog.e(TAG) { "$op n=${refs.size}: MediaStore request unavailable" }
            return ActionResult.Failed(FailReason.UNSUPPORTED)
        }
        val token = tokens.getAndIncrement()
        pending[token] = Pending(op, refs.size, System.currentTimeMillis(), onGranted)
        PotoqLog.i(TAG) { "$op n=${refs.size} token=$token: asking system confirmation ids=${refs.take(MAX_IDS).joinToString(",") { it.id.toString() }}${if (refs.size > MAX_IDS) ",…" else ""}" }
        return ActionResult.NeedsUserConfirmation(PlatformRequest(intent.intentSender), token)
    }

    private fun ids(refs: Collection<MediaRef>) = refs.map { it.id }.distinct()

    override suspend fun trash(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask("trash", refs, requests.trash(refs, true)) { dao.setTrashed(ids(refs), true) }
    }

    override suspend fun restore(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask("restore", refs, requests.trash(refs, false)) { dao.setTrashed(ids(refs), false) }
    }

    override suspend fun deleteForever(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask("deleteForever", refs, requests.delete(refs)) { ids(refs).chunked(900).forEach { dao.deleteIds(it) } }
    }

    override suspend fun setFavorite(refs: Collection<MediaRef>, favorite: Boolean): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask(if (favorite) "favorite" else "unfavorite", refs, requests.favorite(refs, favorite)) { dao.setFavorite(ids(refs), favorite) }
    }

    override suspend fun setArchived(refs: Collection<MediaRef>, archived: Boolean): ActionResult = withContext(Dispatchers.IO) {
        val rows = dao.byIds(ids(refs))
        db.write {
            val existing = rows.associate { it.id to flags.get(it.id) }
            flags.put(rows.map { m -> (existing[m.id] ?: MediaFlagEntity(m.id, m.mediaSig)).copy(isArchived = archived, mediaSig = m.mediaSig) })
            flags.deleteEmpty()
        }
        PotoqLog.i(TAG) { "${if (archived) "archive" else "unarchive"} n=${rows.size} done" }
        ActionResult.Done
    }

    override suspend fun complete(token: Long, granted: Boolean): ActionResult {
        val p = pending.remove(token)
        if (p == null) {
            PotoqLog.w(TAG) { "complete token=$token: unknown or already used" }
            return ActionResult.Failed(FailReason.INVALID_INPUT)
        }
        val waited = System.currentTimeMillis() - p.askedAtMs
        if (!granted) {
            PotoqLog.i(TAG) { "${p.op} n=${p.count} token=$token: cancelled by user after ${waited}ms" }
            return ActionResult.Failed(FailReason.USER_CANCELLED)
        }
        val started = System.currentTimeMillis()
        withContext(Dispatchers.IO) { p.apply() }
        syncer.sync(whileVisible = true)
        PotoqLog.i(TAG) { "${p.op} n=${p.count} token=$token: done (approved after ${waited}ms, applied+synced ${System.currentTimeMillis() - started}ms)" }
        return ActionResult.Done
    }

    override suspend fun deletionWarnings(refs: Collection<MediaRef>): DeletionWarnings = withContext(Dispatchers.IO) {
        val all = ids(refs)
        if (all.isEmpty()) return@withContext DeletionWarnings.none(0)
        val favorite = HashSet<Long>()
        val inUser = HashSet<Long>()
        val protectedIds = HashSet<Long>()
        val protectedAlbums = LinkedHashSet<AlbumId>()
        for (chunk in all.chunked(500)) {
            val list = chunk.joinToString(",")
            favorite += idsWhere("m.id IN ($list) AND m.is_favorite = 1")
            inUser += idsWhere(
                "m.id IN ($list) AND EXISTS(SELECT 1 FROM album_item ai JOIN album a ON a.id = ai.album_id " +
                    "WHERE ai.media_id = m.id AND a.type = ${AlbumTypes.USER})",
            )
            protectedIds += idsWhere("m.id IN ($list) AND ${MediaFilterSql.PROTECTED}")
        }
        if (protectedIds.isNotEmpty()) {
            val list = protectedIds.joinToString(",")
            // 걸린 보호 앨범(물질화 항목 + 분류 앨범) — 폴더 보호는 AlbumId.Folder 로
            dao.ids(
                rawQuery(
                    "SELECT DISTINCT a.id AS id, 0 AS media_type FROM album a JOIN album_item ai ON ai.album_id = a.id " +
                        "WHERE a.is_protected = 1 AND ai.media_id IN ($list)",
                    emptyList(),
                ),
            ).forEach { protectedAlbums += AlbumId.Stored(it.id) }
            dao.ids(
                rawQuery(
                    "SELECT a.id AS id, 0 AS media_type FROM album a WHERE a.type = ${AlbumTypes.CATEGORY} AND a.is_protected = 1 AND EXISTS(" +
                        "SELECT 1 FROM media m WHERE m.id IN ($list) AND ${MediaFilterSql.categoryOf("CAST(a.query_json AS INTEGER)")})",
                    emptyList(),
                ),
            ).forEach { protectedAlbums += AlbumId.Stored(it.id) }
            dao.ids(
                rawQuery(
                    "SELECT DISTINCT m.bucket_id AS id, 0 AS media_type FROM media m JOIN folder_attr fa ON fa.bucket_id = m.bucket_id " +
                        "WHERE fa.is_protected = 1 AND m.id IN ($list)",
                    emptyList(),
                ),
            ).forEach { protectedAlbums += AlbumId.Folder(it.id) }
        }
        val flaggedIds = favorite + inUser + protectedIds
        val albumsOf = HashMap<Long, MutableList<WarnedAlbum>>()
        for (chunk in flaggedIds.toList().chunked(500)) {
            dao.warnedAlbums(chunk).forEach { albumsOf.getOrPut(it.mediaId) { ArrayList() } += WarnedAlbum(AlbumId.Stored(it.albumId), it.name, it.isProtected) }
            dao.protectedFolders(chunk).forEach { albumsOf.getOrPut(it.mediaId) { ArrayList() } += WarnedAlbum(AlbumId.Folder(it.albumId), it.name, true) }
        }
        val flaggedRefs = refs.filter { it.id in flaggedIds }.distinctBy { it.id }
        val rawPairs = rawPairsOf(refs)
        DeletionWarnings(
            total = refs.distinctBy { it.id }.size,
            favoriteCount = favorite.size,
            inUserAlbumCount = inUser.size,
            protectedCount = protectedIds.size,
            protectedAlbumIds = protectedAlbums.toList(),
            flagged = flaggedRefs.toSet(),
            photos = flaggedRefs.map { r ->
                FlaggedPhoto(r, r.id in favorite, r.id in protectedIds, albumsOf[r.id].orEmpty().distinctBy { it.id })
            },
            rawPairs = rawPairs,
        )
    }

    /** 지우기 목록 밖에 남는 RAW+JPEG 짝(2B-18). 후보가 둘 이상이면 짝 없음(잘못된 짝 0). */
    private suspend fun rawPairsOf(refs: Collection<MediaRef>): List<RawPair> {
        val chosen = refs.filter { it.kind == MediaKind.IMAGE }.distinctBy { it.id }
        val ids = chosen.mapTo(HashSet()) { it.id }
        val out = ArrayList<RawPair>()
        val claimed = HashSet<Long>()
        for (chunk in chosen.map { it.id }.chunked(500)) {
            val keys = dao.pairKeys(chunk).associateBy { it.mediaId }
            val candidates = dao.rawPairCandidates(chunk).groupBy { it.mediaId }
            for (id in chunk) {
                val k = keys[id] ?: continue
                val a = RawPairs.Row(id, k.name, k.mime, k.taken)
                val rows = candidates[id].orEmpty().map { RawPairs.Row(it.pairId, it.pairName, it.pairMime, it.pairTaken) }
                val b = RawPairs.pairOf(a, rows) ?: continue
                if (b.id in ids || !claimed.add(b.id)) continue
                out += RawPair(MediaRef(id, MediaKind.IMAGE), MediaRef(b.id, MediaKind.IMAGE), RawPairs.isRaw(b))
            }
        }
        return out
    }

    private suspend fun idsWhere(where: String): List<Long> =
        dao.ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE $where", emptyList())).map { it.id }

    private companion object {
        const val TAG = "Media"
        const val MAX_IDS = 20
    }
}

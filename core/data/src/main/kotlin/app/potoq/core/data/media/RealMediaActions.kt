package app.potoq.core.data.media

import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.user.MediaFlagDao
import app.potoq.core.database.user.MediaFlagEntity
import app.potoq.core.domain.MediaActions
import app.potoq.core.media.action.MediaWriteRequests
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlatformRequest
import app.potoq.core.database.write
import android.app.PendingIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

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
    private val pending = ConcurrentHashMap<Long, suspend () -> Unit>()

    private fun ask(intent: PendingIntent?, onGranted: suspend () -> Unit): ActionResult {
        intent ?: return ActionResult.Failed(FailReason.UNSUPPORTED)
        val token = tokens.getAndIncrement()
        pending[token] = onGranted
        return ActionResult.NeedsUserConfirmation(PlatformRequest(intent.intentSender), token)
    }

    private fun ids(refs: Collection<MediaRef>) = refs.map { it.id }.distinct()

    override suspend fun trash(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask(requests.trash(refs, true)) { dao.setTrashed(ids(refs), true) }
    }

    override suspend fun restore(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask(requests.trash(refs, false)) { dao.setTrashed(ids(refs), false) }
    }

    override suspend fun deleteForever(refs: Collection<MediaRef>): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask(requests.delete(refs)) { ids(refs).chunked(900).forEach { dao.deleteIds(it) } }
    }

    override suspend fun setFavorite(refs: Collection<MediaRef>, favorite: Boolean): ActionResult {
        if (refs.isEmpty()) return ActionResult.Done
        return ask(requests.favorite(refs, favorite)) { dao.setFavorite(ids(refs), favorite) }
    }

    override suspend fun setArchived(refs: Collection<MediaRef>, archived: Boolean): ActionResult = withContext(Dispatchers.IO) {
        val rows = dao.byIds(ids(refs))
        db.write {
            val existing = rows.associate { it.id to flags.get(it.id) }
            flags.put(rows.map { m -> (existing[m.id] ?: MediaFlagEntity(m.id, m.mediaSig)).copy(isArchived = archived, mediaSig = m.mediaSig) })
            flags.deleteEmpty()
        }
        ActionResult.Done
    }

    override suspend fun complete(token: Long, granted: Boolean): ActionResult {
        val apply = pending.remove(token) ?: return ActionResult.Failed(FailReason.INVALID_INPUT)
        if (!granted) return ActionResult.Failed(FailReason.USER_CANCELLED)
        withContext(Dispatchers.IO) { apply() }
        syncer.sync(whileVisible = true)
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
        DeletionWarnings(
            total = refs.size,
            favoriteCount = favorite.size,
            inUserAlbumCount = inUser.size,
            protectedCount = protectedIds.size,
            protectedAlbumIds = protectedAlbums.toList(),
            flagged = refs.filter { it.id in flaggedIds }.toSet(),
        )
    }

    private suspend fun idsWhere(where: String): List<Long> =
        dao.ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE $where", emptyList())).map { it.id }
}

package app.potoq.core.media.store

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import app.potoq.core.common.time.DayKeys
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaSignatures
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.sync.MediaPaths
import app.potoq.core.media.sync.ScanKeyset
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MediaStore `Files` 컬렉션 읽기(ARCHITECTURE 2.6). 쓰기는 하지 않는다.
 * 조회 조건은 언제나 같다: 이미지·동영상, `Android/` 와 숨김 폴더 제외, pending 제외(기본), **휴지통 포함**
 * (`is_trashed` 로 미러에 남겨 되살릴 때 분석 결과가 유지되게 한다).
 */
@Singleton
class MediaStoreScanner @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    fun volumes(): Set<String> = MediaStore.getExternalVolumeNames(context)

    fun version(volume: String): String = MediaStore.getVersion(context, volume)

    fun generation(volume: String): Long = MediaStore.getGeneration(context, volume)

    /**
     * 최신순 키셋 페이지([ScanKeyset]). [after] 가 null 이면 처음부터. 다음 페이지는 [Page.next] 로 이어 읽고, null 이면 끝.
     * 거른 행(숨김 폴더 등)도 커서 위치에는 반영한다.
     */
    fun page(volume: String, sinceGeneration: Long?, after: ScanKeyset.Key?, limit: Int, zone: ZoneId): Page {
        val (selection, args) = selection(sinceGeneration)
        val key = ScanKeyset.query(after, FileColumns.DATE_TAKEN, FileColumns._ID)
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$selection AND ${key.selection}")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args + key.args)
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, key.sortOrder)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val rows = ArrayList<MediaEntity>(limit)
        var raw = 0
        var lastTaken: Long? = null
        var lastId: Long? = null
        resolver.query(MediaStore.Files.getContentUri(volume), PROJECTION, queryArgs, null)?.use { c ->
            val col = Columns(c)
            while (c.moveToNext()) {
                raw++
                lastId = c.getLong(col.id)
                lastTaken = c.longOrNull(col.taken)
                col.read(c, volume, zone)?.let(rows::add)
            }
        }
        return Page(rows, ScanKeyset.next(after, raw, limit, lastTaken, lastId))
    }

    /**
     * 이 볼륨에 지금 있는 모든 `_id`(휴지통 포함, 거르는 경로 제외). 삭제 판정은 스캔이 끝난 뒤 이 집합과의 차이로 한다
     * (4만 개 약 100 ms).
     */
    fun allIds(volume: String): LongArray {
        val (selection, args) = selection(null)
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val projection = arrayOf(FileColumns._ID, FileColumns.RELATIVE_PATH)
        resolver.query(MediaStore.Files.getContentUri(volume), projection, queryArgs, null)?.use { c ->
            val out = LongArray(c.count)
            var i = 0
            while (c.moveToNext()) {
                if (MediaPaths.isExcluded(c.stringOrNull(1))) continue
                out[i++] = c.getLong(0)
            }
            return if (i == out.size) out else out.copyOf(i)
        }
        return LongArray(0)
    }

    class Page(val rows: List<MediaEntity>, val next: ScanKeyset.Key?) {
        val isLast: Boolean get() = next == null
    }

    private fun selection(sinceGeneration: Long?): Pair<String, Array<String>> {
        val base = "${FileColumns.MEDIA_TYPE} IN (${MediaTypes.IMAGE}, ${MediaTypes.VIDEO})" +
            " AND (${FileColumns.RELATIVE_PATH} IS NULL OR (${FileColumns.RELATIVE_PATH} NOT LIKE 'Android/%'" +
            " AND ${FileColumns.RELATIVE_PATH} NOT LIKE '.%' AND ${FileColumns.RELATIVE_PATH} NOT LIKE '%/.%'))"
        return if (sinceGeneration == null) {
            base to emptyArray()
        } else {
            "$base AND ${FileColumns.GENERATION_MODIFIED} > ?" to arrayOf(sinceGeneration.toString())
        }
    }

    private class Columns(c: Cursor) {
        val id = c.getColumnIndexOrThrow(FileColumns._ID)
        val type = c.getColumnIndexOrThrow(FileColumns.MEDIA_TYPE)
        val mime = c.getColumnIndexOrThrow(FileColumns.MIME_TYPE)
        val name = c.getColumnIndexOrThrow(FileColumns.DISPLAY_NAME)
        val path = c.getColumnIndexOrThrow(FileColumns.RELATIVE_PATH)
        val bucketId = c.getColumnIndexOrThrow(FileColumns.BUCKET_ID)
        val bucketName = c.getColumnIndexOrThrow(FileColumns.BUCKET_DISPLAY_NAME)
        val taken = c.getColumnIndexOrThrow(FileColumns.DATE_TAKEN)
        val added = c.getColumnIndexOrThrow(FileColumns.DATE_ADDED)
        val modified = c.getColumnIndexOrThrow(FileColumns.DATE_MODIFIED)
        val generation = c.getColumnIndexOrThrow(FileColumns.GENERATION_MODIFIED)
        val size = c.getColumnIndexOrThrow(FileColumns.SIZE)
        val width = c.getColumnIndexOrThrow(FileColumns.WIDTH)
        val height = c.getColumnIndexOrThrow(FileColumns.HEIGHT)
        val orientation = c.getColumnIndexOrThrow(FileColumns.ORIENTATION)
        val duration = c.getColumnIndexOrThrow(FileColumns.DURATION)
        val favorite = c.getColumnIndexOrThrow(FileColumns.IS_FAVORITE)
        val trashed = c.getColumnIndexOrThrow(FileColumns.IS_TRASHED)
        val expires = c.getColumnIndexOrThrow(FileColumns.DATE_EXPIRES)

        fun read(c: Cursor, volume: String, zone: ZoneId): MediaEntity? {
            val relativePath = c.stringOrNull(path)
            if (MediaPaths.isExcluded(relativePath)) return null
            val displayName = c.stringOrNull(name)
            val dateTaken = c.longOrNull(taken)?.takeIf { it > 0 }
            val dateAdded = c.longOrNull(added)
            val sortKey = dateTaken ?: ((dateAdded ?: c.longOrNull(modified) ?: 0L) * 1000)
            val dayKey = DayKeys.of(sortKey, zone)
            val sizeBytes = c.longOrNull(size)
            return MediaEntity(
                id = c.getLong(id),
                volumeName = volume,
                mediaType = c.getInt(type),
                mime = c.stringOrNull(mime),
                displayName = displayName,
                relativePath = relativePath,
                bucketId = c.longOrNull(bucketId),
                bucketName = c.stringOrNull(bucketName),
                dateTaken = dateTaken,
                dateAdded = dateAdded,
                dateModified = c.longOrNull(modified),
                generationModified = c.longOrNull(generation),
                sortKey = sortKey,
                dayKey = dayKey,
                monthKey = dayKey / 100,
                sizeBytes = sizeBytes,
                width = c.intOrNull(width),
                height = c.intOrNull(height),
                orientation = c.intOrNull(orientation),
                durationMs = c.longOrNull(duration),
                isFavorite = c.getInt(favorite) != 0,
                isTrashed = c.getInt(trashed) != 0,
                dateExpires = if (c.getInt(trashed) != 0) c.longOrNull(expires) else null,
                source = MediaPaths.sourceOf(relativePath),
                screenshotApp = MediaPaths.screenshotApp(displayName),
                mediaSig = MediaSignatures.of(relativePath, displayName, sizeBytes, dateTaken),
            )
        }
    }

    companion object {
        private val PROJECTION = arrayOf(
            FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.MIME_TYPE, FileColumns.DISPLAY_NAME,
            FileColumns.RELATIVE_PATH, FileColumns.BUCKET_ID, FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.DATE_TAKEN, FileColumns.DATE_ADDED, FileColumns.DATE_MODIFIED, FileColumns.GENERATION_MODIFIED,
            FileColumns.SIZE, FileColumns.WIDTH, FileColumns.HEIGHT, FileColumns.ORIENTATION, FileColumns.DURATION,
            FileColumns.IS_FAVORITE, FileColumns.IS_TRASHED, FileColumns.DATE_EXPIRES,
        )

        /** 그리드·뷰어용 content URI(이미지·동영상 컬렉션). */
        fun contentUri(id: Long, mediaType: Int): Uri = android.content.ContentUris.withAppendedId(
            if (mediaType == MediaTypes.VIDEO) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            id,
        )
    }
}

private fun Cursor.stringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)
private fun Cursor.longOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)
private fun Cursor.intOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)

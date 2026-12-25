package app.potoq.core.media.motion

import android.content.Context
import android.net.Uri
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.MotionCodes
import app.potoq.core.database.write
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaStoreScanner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 움직이는 사진 안 동영상 구간(파일 안 바이트 위치). */
data class MotionRange(val kind: Int, val offset: Long, val length: Long)

/**
 * 움직이는 사진 판별(V-06). 원본은 읽기만 한다.
 * - JPEG: XMP `GCamera:MicroVideoOffset` 또는 `Container:Item Semantic="MotionPhoto" Length` (끝에서부터 길이),
 *   없으면 삼성 SEF 트레일러(`SEFT`)의 `MotionPhoto_Data` 항목.
 * - HEIC: 삼성은 최상위 `mpvd` 상자에 MP4 를 넣는다.
 * 결과는 `media.motion_kind/offset/length` 에 남기고, 동기화가 끝난 뒤 조금씩 처리한다([scanPending]).
 */
@Singleton
class MotionPhotos @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: PotoqDatabase,
    private val media: MediaDao,
) {
    /** 아직 확인하지 않은 사진을 [limit] 장까지 판별. 반환 = 확인한 수. */
    suspend fun scanPending(limit: Int = 500): Int = withContext(Dispatchers.IO) {
        media.markMotionNotApplicable()
        val pending = media.motionUnchecked(limit)
        val results = pending.map { p ->
            coroutineContext.ensureActive()
            p.id to runCatching { probe(MediaStoreScanner.contentUri(p.id, MediaTypes.IMAGE)) }
                .onFailure { e -> PotoqLog.w(MediaLog.MEDIA) { "probe ${p.id}: ${e.javaClass.simpleName}" } }
                .getOrNull()
        }
        // 행마다 따로 쓰면 커밋 비용이 판별보다 크다 → 한 트랜잭션.
        db.write { results.forEach { (id, r) -> media.setMotion(id, r?.kind ?: MotionCodes.NONE, r?.offset, r?.length) } }
        val found = results.count { it.second != null }
        if (pending.isNotEmpty()) PotoqLog.i(MediaLog.MEDIA) { "motion scanned=${pending.size} found=$found" }
        pending.size
    }

    fun probe(uri: Uri): MotionRange? =
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { MotionProbe.probe(it) }
        }

    private companion object {
    }
}

/** 파일 내용만 보는 판별(JVM 단위 시험 가능). */
object MotionProbe {
    fun probe(ch: FileChannel): MotionRange? {
        val head = read(ch, 0, 12)
        return when {
            head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> probeJpeg(ch)
            head.size >= 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp" -> probeHeic(ch)
            else -> null
        }
    }

    private fun probeJpeg(ch: FileChannel): MotionRange? {
        val size = ch.size()
        jpegXmp(ch)?.let { xmp ->
            val micro = MICRO_OFFSET.find(xmp)?.groupValues?.get(1)?.toLongOrNull()
            val item = ITEM_LENGTH.find(xmp)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toLongOrNull()
            val len = micro ?: item
            if (len != null && len in 1 until size) return MotionRange(MotionCodes.JPEG_XMP, size - len, len)
        }
        return samsungSef(ch)
    }

    /** APP1 XMP 세그먼트 문자열. SOS 를 만나면 멈춘다. */
    private fun jpegXmp(ch: FileChannel): String? {
        var pos = 2L
        while (pos + 4 < ch.size()) {
            val m = read(ch, pos, 4)
            if (m[0] != 0xFF.toByte()) return null
            val marker = m[1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) return null
            val len = ((m[2].toInt() and 0xFF) shl 8) or (m[3].toInt() and 0xFF)
            if (marker == 0xE1 && len > XMP_NS.length + 2) {
                val body = read(ch, pos + 4, len - 2)
                val s = String(body, Charsets.ISO_8859_1)
                if (s.startsWith(XMP_NS)) return s
            }
            pos += 2 + len
        }
        return null
    }

    /** 삼성 SEF 트레일러: ... [SEFH ver count (pad type off len)*] [size LE]["SEFT"]. */
    private fun samsungSef(ch: FileChannel): MotionRange? {
        val size = ch.size()
        if (size < 16) return null
        val tail = ByteBuffer.wrap(read(ch, size - 8, 8)).order(ByteOrder.LITTLE_ENDIAN)
        val sefSize = tail.int.toLong()
        if (String(tail.array(), 4, 4, Charsets.US_ASCII) != "SEFT" || sefSize <= 12 || sefSize > size) return null
        val sefStart = size - 8 - sefSize
        val head = ByteBuffer.wrap(read(ch, sefStart, 12)).order(ByteOrder.LITTLE_ENDIAN)
        if (String(head.array(), 0, 4, Charsets.US_ASCII) != "SEFH") return null
        head.position(8)
        val count = head.int.coerceIn(0, 64)
        val dir = ByteBuffer.wrap(read(ch, sefStart + 12, count * 12)).order(ByteOrder.LITTLE_ENDIAN)
        repeat(count) {
            dir.short
            val type = dir.short.toInt() and 0xFFFF
            val back = dir.int.toLong()
            val len = dir.int.toLong()
            if (type == SEF_MOTION) {
                val dataStart = sefStart - back
                val nameHdr = ByteBuffer.wrap(read(ch, dataStart, 8)).order(ByteOrder.LITTLE_ENDIAN)
                nameHdr.int
                val nameLen = nameHdr.int.toLong()
                val offset = dataStart + 8 + nameLen
                val length = len - 8 - nameLen
                if (offset in 0 until size && length > 0 && offset + length <= size) return MotionRange(MotionCodes.JPEG_XMP, offset, length)
            }
        }
        return null
    }

    /** 최상위 상자를 돌며 `mpvd` 를 찾는다. */
    private fun probeHeic(ch: FileChannel): MotionRange? {
        val size = ch.size()
        var pos = 0L
        while (pos + 8 <= size) {
            val h = ByteBuffer.wrap(read(ch, pos, 16))
            var boxSize = h.int.toLong() and 0xFFFFFFFFL
            val type = String(h.array(), 4, 4, Charsets.US_ASCII)
            var header = 8L
            if (boxSize == 1L) {
                boxSize = h.long
                header = 16
            } else if (boxSize == 0L) {
                boxSize = size - pos
            }
            if (boxSize < header) return null
            if (type == "mpvd") return MotionRange(MotionCodes.HEIC_SEFD, pos + header, boxSize - header)
            pos += boxSize
        }
        return null
    }

    private fun read(ch: FileChannel, at: Long, n: Int): ByteArray {
        val buf = ByteBuffer.allocate(n)
        var p = at
        while (buf.hasRemaining()) {
            val r = ch.read(buf, p)
            if (r <= 0) break
            p += r
        }
        return buf.array().copyOf(buf.position())
    }

    private const val XMP_NS = "http://ns.adobe.com/xap/1.0/\u0000"
    private const val SEF_MOTION = 0x0A30
    private val MICRO_OFFSET = Regex("""MicroVideoOffset\s*=\s*"(\d+)"""")
    private val ITEM_LENGTH = Regex("""Item:Semantic\s*=\s*"MotionPhoto"[^>]*?Item:Length\s*=\s*"(\d+)"|Item:Length\s*=\s*"(\d+)"[^>]*?Item:Semantic\s*=\s*"MotionPhoto"""")
}

package app.potoq.core.media.share

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.provider.MediaStore
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 바구니 PDF(B-05): A4(595×842 pt), 여백 24 pt, 장당 한 페이지, 이미지 긴 변 최대 2,000 px(비율 유지, 가운데).
 * 동영상은 MediaStore 썸네일(대표 장면)로 한 페이지. 결과는 `cacheDir/pdf/`.
 */
@Singleton
class PdfBuilder @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir get() = File(context.cacheDir, "pdf").apply { mkdirs() }

    fun fileOf(id: String) = File(dir, "$id.pdf")

    suspend fun build(id: String, refs: List<MediaRef>, onPage: (Int) -> Unit): File {
        val out = fileOf(id)
        val doc = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        try {
            coroutineScope {
                // 디코딩이 시간 대부분 → [AHEAD] 장 앞서 풀어 두고, 페이지 그리기는 순서대로(PdfDocument 는 한 스레드).
                val decoded = refs.map { ref -> async(Dispatchers.IO, start = CoroutineStart.LAZY) { load(ref) } }
                for (i in refs.indices) {
                    ensureActive()
                    for (k in i until minOf(i + AHEAD, refs.size)) decoded[k].start()
                    val bitmap = decoded[i].await()
                    drawPage(doc, i + 1, bitmap, paint)
                    bitmap.recycle()
                    onPage(i + 1)
                }
            }
            out.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        return out
    }

    private fun drawPage(doc: PdfDocument, number: Int, bitmap: Bitmap, paint: Paint) {
        val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, number).create())
        page.canvas.drawColor(Color.WHITE)
        val box = RectF(MARGIN, MARGIN, A4_W - MARGIN, A4_H - MARGIN)
        val scale = minOf(box.width() / bitmap.width, box.height() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val left = box.left + (box.width() - w) / 2
        val top = box.top + (box.height() - h) / 2
        page.canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h), paint)
        doc.finishPage(page)
    }

    private fun load(ref: MediaRef): Bitmap {
        val uri = MediaStoreScanner.contentUri(ref.id, if (ref.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE)
        if (ref.kind == MediaKind.VIDEO) return context.contentResolver.loadThumbnail(uri, android.util.Size(MAX_SIDE, MAX_SIDE), null)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = maxOf(info.size.width, info.size.height)
            if (long > MAX_SIDE) {
                val s = MAX_SIDE.toFloat() / long
                decoder.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
            }
        }
    }

    /** Download 폴더에 복사(MediaStore.Downloads, 권한 불필요). 저장된 이름이 겹치면 시스템이 번호를 붙인다. */
    fun saveToDownloads(file: File, displayName: String): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return false
        return try {
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            true
        } catch (e: java.io.IOException) {
            resolver.delete(uri, null, null)
            false
        }
    }

    fun clean() = dir.deleteRecursively()

    private companion object {
        const val A4_W = 595
        const val A4_H = 842
        const val MARGIN = 24f
        const val MAX_SIDE = 2_000
        const val AHEAD = 3
    }
}

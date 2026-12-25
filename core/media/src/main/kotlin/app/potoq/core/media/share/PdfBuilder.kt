package app.potoq.core.media.share

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.provider.MediaStore
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/**
 * 바구니 PDF(B-05): A4(595×842 pt), 여백 24 pt, 장당 한 페이지, 이미지 긴 변 최대 2,000 px(비율 유지, 가운데).
 * 동영상은 MediaStore 썸네일(대표 장면)로 한 페이지. 결과는 `cacheDir/pdf/`.
 *
 * 메모리: 장마다 디코딩 → JPEG(품질 [JPEG_QUALITY])로 압축 → 비트맵 해제 → [JpegPdfWriter] 로 파일에 바로 쓴다.
 * 동시에 잡는 비트맵은 앞서 푸는 [AHEAD] 장뿐이라 바구니 크기와 상관없이 일정하다.
 */
@Singleton
class PdfBuilder @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir get() = File(context.cacheDir, "pdf").apply { mkdirs() }

    fun fileOf(id: String) = File(dir, "$id.pdf")

    suspend fun build(id: String, refs: List<MediaRef>, onPage: (Int) -> Unit): File {
        val out = fileOf(id)
        val started = System.nanoTime()
        try {
            JpegPdfWriter(out.outputStream(), A4_W, A4_H, MARGIN).use { pdf ->
                coroutineScope {
                    // 디코딩·압축이 시간 대부분 → [AHEAD] 장 앞서 처리해 두고, 쓰기는 순서대로.
                    val pages = refs.map { ref -> async(Dispatchers.IO, start = CoroutineStart.LAZY) { encode(ref) } }
                    for (i in refs.indices) {
                        ensureActive()
                        for (k in i until minOf(i + AHEAD, refs.size)) pages[k].start()
                        val page = pages[i].await()
                        pdf.addPage(page.jpeg, page.width, page.height)
                        onPage(i + 1)
                    }
                }
            }
        } catch (e: Throwable) {
            out.delete()
            if (e is kotlinx.coroutines.CancellationException) PotoqLog.i(MediaLog.MEDIA) { "pdf cancelled pages=${refs.size}" }
            else PotoqLog.e(MediaLog.MEDIA) { "pdf failed pages=${refs.size} cause=${e.javaClass.simpleName}" }
            throw e
        }
        PotoqLog.i(MediaLog.MEDIA) { "pdf pages=${refs.size} ${(System.nanoTime() - started) / 1_000_000}ms ${out.length() / 1024}KB" }
        return out
    }

    private class Page(val jpeg: ByteArray, val width: Int, val height: Int)

    private fun encode(ref: MediaRef): Page {
        val bitmap = load(ref)
        try {
            val bytes = ByteArrayOutputStream(bitmap.width * bitmap.height / 4)
            // PDF 는 알파가 없다: 투명 부분은 흰색 위에 그린 것처럼 보이도록 흰 바탕에 합친다.
            val opaque = if (bitmap.hasAlpha()) bitmap.onWhite() else bitmap
            try {
                opaque.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes)
            } finally {
                if (opaque !== bitmap) opaque.recycle()
            }
            return Page(bytes.toByteArray(), bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    private fun Bitmap.onWhite(): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(this@onWhite, 0f, 0f, null)
        }
        return out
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
        const val JPEG_QUALITY = 88
    }
}

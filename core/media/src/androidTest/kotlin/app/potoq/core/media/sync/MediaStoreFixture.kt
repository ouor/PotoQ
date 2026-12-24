package app.potoq.core.media.sync

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore

/**
 * 시험용 MediaStore 이미지(사람·개인정보 없는 단색 64×64 JPEG). `Pictures/PotoqTest/` 에만 넣고 시험 끝에 지운다.
 * 촬영 시각은 [startMs] 에서 과거로 [stepMs] 씩.
 */
class MediaStoreFixture(private val context: Context) {
    private val created = ArrayList<Uri>()
    private val jpeg: ByteArray by lazy {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 160, 200)) }
        java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    fun insert(count: Int, startMs: Long, stepMs: Long = 3_600_000L, prefix: String = "potoq_test"): List<Uri> {
        val out = ArrayList<Uri>(count)
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        repeat(count) { i ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "${prefix}_${System.nanoTime()}_$i.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PotoqTest/")
                put(MediaStore.Images.Media.DATE_TAKEN, startMs - i * stepMs)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("insert failed")
            resolver.openOutputStream(uri)!!.use { it.write(jpeg) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            out += uri
        }
        created += out
        return out
    }

    /** 큰 합성 JPEG(그라디언트+격자, 사진처럼 압축량이 있음). [gps] 면 EXIF 위치(서울 시청)를 넣는다. */
    fun insertLarge(count: Int, width: Int, height: Int, gps: Boolean = false, startMs: Long = System.currentTimeMillis()): List<Uri> {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.rgb(30, 90, 160), Color.rgb(230, 180, 90), android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val line = android.graphics.Paint().apply { color = Color.WHITE; strokeWidth = 3f }
        for (x in 0 until width step 97) canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), line)
        for (y in 0 until height step 89) canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), line)
        val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        bmp.recycle()
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val out = ArrayList<Uri>(count)
        repeat(count) { i ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "potoq_large_${System.nanoTime()}_$i.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PotoqTest/")
                put(MediaStore.Images.Media.DATE_TAKEN, startMs - i * 60_000L)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("insert failed")
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            if (gps) {
                resolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
                    androidx.exifinterface.media.ExifInterface(pfd.fileDescriptor).apply {
                        setLatLong(37.5663, 126.9779)
                        saveAttributes()
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            out += uri
        }
        created += out
        return out
    }

    fun delete(uris: Collection<Uri>) {
        uris.forEach { context.contentResolver.delete(it, null, null) }
        created.removeAll(uris.toSet())
    }

    /** 이 시험이 만든 파일 전부 + 이전 시험이 남긴 PotoqTest 폴더 파일. */
    fun cleanup() {
        delete(created.toList())
        context.contentResolver.delete(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            "${MediaStore.Images.Media.RELATIVE_PATH} = ?",
            arrayOf("Pictures/PotoqTest/"),
        )
    }
}

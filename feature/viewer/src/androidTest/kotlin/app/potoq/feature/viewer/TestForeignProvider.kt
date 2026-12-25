package app.potoq.feature.viewer

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 시험용 "다른 앱" provider(2B-10·2B-11). MediaStore 에 아무것도 쓰지 않는다: 메모리에서 만든 바이트를
 * 시험 APK 의 cache 파일로 내보내고, 시험이 끝나면 [clear] 로 지운다.
 * - `content://app.potoq.test.foreign/IMG_20261225_151203.jpg`: 64×48 합성 JPEG
 * - `content://app.potoq.test.foreign/broken_20261225.jpg`: JPEG 머리만 있고 나머지는 쓰레기(디코딩 실패)
 */
class TestForeignProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any?>(uri.lastPathSegment, bytes(uri).size.toLong())) }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = requireNotNull(context)
        val file = File(ctx.cacheDir, "foreign-test").apply { mkdirs() }.resolve(requireNotNull(uri.lastPathSegment))
        file.writeBytes(bytes(uri))
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "app.potoq.test.foreign"
        const val GOOD = "IMG_20261225_151203.jpg"
        const val BROKEN = "broken_20261225.jpg"

        fun uri(name: String): Uri = Uri.parse("content://$AUTHORITY/$name")

        private val good: ByteArray by lazy {
            val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 200)) }
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }

        // SOI + APP0 머리 뒤에 쓰레기: 형식은 JPEG 로 보이지만 디코딩은 실패한다.
        private val broken: ByteArray by lazy { good.copyOf(20) + ByteArray(2_000) { (it * 31).toByte() } }

        fun bytes(uri: Uri): ByteArray = if (uri.lastPathSegment == BROKEN) broken else good

        fun clear(cacheDir: File) {
            File(cacheDir, "foreign-test").deleteRecursively()
        }
    }
}

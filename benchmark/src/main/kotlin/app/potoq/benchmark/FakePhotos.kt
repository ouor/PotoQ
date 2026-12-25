package app.potoq.benchmark

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.MediaStore
import android.util.Log
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 측정용 가짜 사진. 시험 전용 폴더([RELATIVE_PATH]) 에만 넣고 끝나면 지운다(TEAM_RULES: 기기에 올린 시험 파일은 지운다).
 * 이 테스트 APK 가 소유자로 넣으므로 권한·사용자 확인 없이 넣고 지울 수 있다(API 29+ MediaStore 소유 규칙).
 * 사진은 64×48 단색+줄무늬 JPEG(약 1 KB), 찍은 시각은 3시간 간격으로 거슬러 올라가 날짜 머리글이 생긴다.
 */
object FakePhotos {
    const val RELATIVE_PATH = "Pictures/PotoqBench/"
    private const val TAG = "PotoqBench"
    private val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun count(context: Context): Int = context.contentResolver.query(
        collection,
        arrayOf(MediaStore.Images.Media._ID),
        "${MediaStore.Images.Media.RELATIVE_PATH} = ?",
        arrayOf(RELATIVE_PATH),
        null,
    )?.use { it.count } ?: 0

    /** [target] 장이 될 때까지 넣는다(이미 있으면 그만큼 건너뛴다). */
    fun seed(context: Context, target: Int) {
        val have = count(context)
        if (have >= target) return
        val jpegs = (0 until 12).map { variant(it) }
        val now = System.currentTimeMillis()
        val done = AtomicInteger(have)
        val pool = Executors.newFixedThreadPool(8)
        val t0 = System.nanoTime()
        for (i in have until target) {
            pool.execute {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "bench_%05d.jpg".format(i))
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
                    put(MediaStore.Images.Media.DATE_TAKEN, now - i * 3L * 60 * 60 * 1000)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val cr = context.contentResolver
                val uri = cr.insert(collection, values) ?: error("insert failed at $i")
                cr.openOutputStream(uri)!!.use { it.write(jpegs[i % jpegs.size]) }
                cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                val n = done.incrementAndGet()
                if (n % 5_000 == 0) Log.i(TAG, "seeded $n/$target")
            }
        }
        pool.shutdown()
        check(pool.awaitTermination(30, TimeUnit.MINUTES)) { "seeding timed out" }
        Log.i(TAG, "seeded ${done.get()} in ${(System.nanoTime() - t0) / 1_000_000} ms")
    }

    /** 시험 폴더의 사진을 모두 지운다(이 APK 가 넣은 것만 지울 수 있다). */
    fun clear(context: Context): Int {
        val n = context.contentResolver.delete(collection, "${MediaStore.Images.Media.RELATIVE_PATH} = ?", arrayOf(RELATIVE_PATH))
        Log.i(TAG, "removed $n")
        return n
    }

    private fun variant(i: Int): ByteArray {
        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.HSVToColor(floatArrayOf(i * 30f, 0.5f, 0.8f)))
        val p = Paint().apply { color = Color.WHITE; strokeWidth = 3f }
        repeat(i % 5 + 1) { k -> c.drawLine(0f, k * 9f + 4f, 64f, k * 9f + 4f, p) }
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray().also { bmp.recycle() }
    }
}

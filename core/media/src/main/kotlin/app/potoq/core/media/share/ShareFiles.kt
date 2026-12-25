package app.potoq.core.media.share

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.motion.MotionProbe
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 공유 선택기에서 고른 앱. */
data class ChosenTarget(val sessionId: Long, val packageName: String, val label: String)

/**
 * 공유(B-03, B-04). 원본은 MediaStore content URI 그대로 보낸다. 위치 빼기면 `cacheDir/share/<세션>/` 에 사본을 만들어
 * GPS 태그를 지운다(원본 불변). HEIC 등 ExifInterface 가 쓰지 못하는 형식은 JPEG(품질 95)로 다시 만든다(메타데이터 전부 빠짐).
 * 동영상은 위치를 지울 방법이 없어 원본 그대로 보낸다 — [Prepared.unstrippedVideos] 로 알린다.
 */
@Singleton
class ShareFiles @Inject constructor(@ApplicationContext private val context: Context) {
    private val authority get() = "${context.packageName}.potoq.share"
    private val shareRoot get() = File(context.cacheDir, "share")

    /** [sessionDir] = 위치를 뺀 사본 폴더(없으면 null). 정리([PreparedCache])에서 방금 것은 남긴다. */
    class Prepared(val intent: Intent, val unstrippedVideos: Int, val sessionDir: File? = null)

    /** [targetPackage] 가 있으면 선택기 없이 그 앱으로(최근 보낸 앱 바로가기). */
    fun prepare(sessionId: Long, refs: List<MediaRef>, stripLocation: Boolean, targetPackage: String? = null): Prepared {
        var videos = 0
        val started = System.nanoTime()
        val uris = refs.map { ref ->
            val original = uriOf(ref)
            when {
                !stripLocation -> original
                ref.kind == MediaKind.VIDEO -> original.also { videos++ }
                else -> try {
                    strippedCopy(sessionId, ref, original)
                } catch (e: Exception) {
                    // 예외 메시지에 경로가 들어갈 수 있어 종류만 남긴다.
                    PotoqLog.e(MediaLog.MEDIA) { "strip location failed id=${ref.id} cause=${e.javaClass.simpleName}" }
                    throw e
                }
            }
        }
        val mimes = refs.map { if (it.kind == MediaKind.VIDEO) "video/*" else "image/*" }.distinct()
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimes.singleOrNull() ?: "*/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        PotoqLog.i(MediaLog.MEDIA) {
            "share session=$sessionId n=${refs.size} stripLocation=$stripLocation unstrippedVideos=$videos" +
                " direct=${targetPackage != null} ${(System.nanoTime() - started) / 1_000_000}ms"
        }
        val dir = File(shareRoot, sessionId.toString()).takeIf { it.exists() }
        return Prepared(if (targetPackage != null) send.setPackage(targetPackage) else chooser(sessionId, send), videos, dir)
    }

    /** 파일 하나(PDF 등) 공유. */
    fun prepareFile(sessionId: Long, file: File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(context, authority, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return chooser(sessionId, send)
    }

    private fun chooser(sessionId: Long, send: Intent): Intent {
        val callback = PendingIntent.getBroadcast(
            context, sessionId.toInt(),
            Intent(context, ShareChosenReceiver::class.java).putExtra(EXTRA_SESSION, sessionId),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Intent.createChooser(send, null, callback.intentSender)
    }

    private fun strippedCopy(sessionId: Long, ref: MediaRef, original: Uri): Uri {
        val dir = File(shareRoot, sessionId.toString()).apply { mkdirs() }
        val mime = context.contentResolver.getType(original).orEmpty()
        val writable = mime == "image/jpeg" || mime == "image/png" || mime == "image/webp"
        val file = File(dir, "${ref.id}.${if (writable) mime.substringAfter('/').replace("jpeg", "jpg") else "jpg"}")
        if (writable) {
            context.contentResolver.openInputStream(original)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            // 움직이는 사진의 동영상(위치가 들어 있을 수 있음)은 잘라 낸다. 앞쪽 정지 사진은 그대로 유효한 JPEG 다.
            RandomAccessFile(file, "rw").use { raf ->
                MotionProbe.probe(raf.channel)?.let { raf.channel.truncate(it.offset) }
            }
            ExifInterface(file).apply {
                GPS_TAGS.forEach { setAttribute(it, null) }
                setAttribute(ExifInterface.TAG_XMP, null) // XMP 에도 위치·동영상 정보가 들어갈 수 있다
                saveAttributes()
            }
        } else {
            // HEIC 등: 긴 변을 [STRIP_MAX_SIDE] 로 줄여 디코딩한다(고화소 원본 해상도는 수백 MB).
            val bitmap = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, original)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val long = maxOf(info.size.width, info.size.height)
                    if (long > STRIP_MAX_SIDE) {
                        val k = STRIP_MAX_SIDE.toFloat() / long
                        decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                    }
                }
            } catch (e: OutOfMemoryError) {
                throw IOException("not enough memory to strip location from ${ref.id}", e)
            }
            try {
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            } finally {
                bitmap.recycle()
            }
            // HEIC 는 ExifInterface 가 쓸 수 없어 다시 만든다(보안 리뷰 c2 #7). 위치 말고는 원본 EXIF 를 옮겨
            // 찍은 날짜·카메라 정보가 남게 한다. 방향은 디코딩에서 이미 돌렸으므로 NORMAL.
            runCatching { copyNonLocationExif(original, file) }
                .onFailure { PotoqLog.w(MediaLog.MEDIA) { "exif copy failed id=${ref.id} cause=${it.javaClass.simpleName}" } }
        }
        return FileProvider.getUriForFile(context, authority, file)
    }

    private fun copyNonLocationExif(original: Uri, target: File) {
        val src = context.contentResolver.openInputStream(original)?.use { ExifInterface(it) } ?: return
        val dst = ExifInterface(target)
        for (tag in KEPT_TAGS) src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
        dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        dst.saveAttributes()
    }

    /** 끝난 세션의 사본 삭제(보낸 뒤·앱 시작 시). */
    fun clean(sessionId: Long? = null) {
        val target = if (sessionId == null) shareRoot else File(shareRoot, sessionId.toString())
        target.deleteRecursively()
    }

    private fun uriOf(ref: MediaRef): Uri =
        MediaStoreScanner.contentUri(ref.id, if (ref.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE)

    companion object {
        internal const val EXTRA_SESSION = "app.potoq.share.SESSION"

        private val _chosen = MutableSharedFlow<ChosenTarget>(extraBufferCapacity = 8)
        val chosen: SharedFlow<ChosenTarget> = _chosen.asSharedFlow()

        internal fun emitChosen(context: Context, sessionId: Long, component: ComponentName) {
            val pm = context.packageManager
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(component.packageName, 0)).toString() }
                .getOrDefault(component.packageName)
            _chosen.tryEmit(ChosenTarget(sessionId, component.packageName, label))
        }

        private const val STRIP_MAX_SIDE = 4_096

        /** 다시 만든 JPEG 로 옮기는 태그: 날짜·카메라·노출. 위치(GPS·XMP)·미리보기·제조사 메모는 옮기지 않는다. */
        private val KEPT_TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_COLOR_SPACE,
        )

        private val GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE,
            ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
            ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DIFFERENTIAL, ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
        )
    }
}

/** 공유 선택기 콜백. 앱 내부 PendingIntent 로만 불린다(exported=false). */
class ShareChosenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = intent.getLongExtra(ShareFiles.EXTRA_SESSION, -1)
        val component = intent.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT, ComponentName::class.java) ?: return
        if (session >= 0) ShareFiles.emitChosen(context, session, component)
    }
}

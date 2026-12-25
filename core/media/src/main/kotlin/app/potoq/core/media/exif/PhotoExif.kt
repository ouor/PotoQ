package app.potoq.core.media.exif

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.media.log.MediaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** 정보 패널(S2-50)의 촬영 정보. 없는 값은 null(UI 는 그 행을 그리지 않는다). 좌표는 ACCESS_MEDIA_LOCATION 이 있을 때만. */
data class PhotoExif(
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLengthMm: Float? = null,
    val focalLength35mm: Int? = null,
    val fNumber: Float? = null,
    val exposureTimeS: Double? = null,
    val iso: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/**
 * 사진 한 장의 EXIF 를 기기 안에서만 읽는다(네트워크 없음, DB 저장 없음). JPEG·HEIC·DNG 등 ExifInterface 가 읽는 형식.
 * 원본(setRequireOriginal)은 위치 권한이 있을 때만 열린다. 안 되면 일반 스트림으로 읽어 카메라 정보만 채운다
 * (시스템이 위치를 가린 사본).
 */
@Singleton
class ExifReader @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    fun read(uri: Uri): PhotoExif? {
        val original = runCatching { open(MediaStore.setRequireOriginal(uri)) }.getOrNull()
        val withLocation = original != null
        return runCatching {
            (original ?: open(uri))?.use { parse(ExifInterface(it), withLocation) }
        }.onFailure { e ->
            // 예외 객체는 넘기지 않는다: 메시지·스택에 파일 경로가 들어 있다(ADR-0012). 종류만.
            MediaLog.eThrottled(MediaLog.MEDIA, "exif:${e.javaClass.simpleName}") { "exif read failed cause=${e.javaClass.simpleName}" }
        }.getOrNull()
    }

    private fun open(uri: Uri): InputStream? = resolver.openInputStream(uri)

    companion object {
        fun parse(exif: ExifInterface, withLocation: Boolean): PhotoExif? {
            fun text(tag: String) = exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() }
            val latLong = if (withLocation) exif.latLong else null
            val e = PhotoExif(
                cameraMake = text(ExifInterface.TAG_MAKE),
                cameraModel = text(ExifInterface.TAG_MODEL),
                lensModel = text(ExifInterface.TAG_LENS_MODEL),
                focalLengthMm = ExifValues.positive(exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0))?.toFloat(),
                focalLength35mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0).takeIf { it > 0 },
                fNumber = ExifValues.positive(exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0))?.toFloat(),
                exposureTimeS = ExifValues.positive(exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)),
                iso = ExifValues.iso(text(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)),
                latitude = latLong?.get(0),
                longitude = latLong?.get(1),
            )
            if (e == PhotoExif()) return null
            PotoqLog.d(MediaLog.MEDIA) { "exif ok camera=${e.cameraModel != null} lens=${e.lensModel != null} location=${e.latitude != null}" }
            return e
        }
    }
}

/** EXIF 값 정리(순수 함수, JVM 테스트). */
object ExifValues {
    fun positive(v: Double): Double? = v.takeIf { it > 0.0 && it.isFinite() }

    /** ISO 는 여러 값("100,200")으로 오기도 한다. 첫 양수. */
    fun iso(raw: String?): Int? = raw?.split(',', ' ')?.firstNotNullOfOrNull { it.trim().toIntOrNull()?.takeIf { v -> v > 0 } }
}

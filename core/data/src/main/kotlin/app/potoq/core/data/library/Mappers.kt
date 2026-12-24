package app.potoq.core.data.library

import app.potoq.core.database.media.IdType
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaRow
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.MotionCodes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.model.MotionKind

internal fun kindOf(mediaType: Int) = if (mediaType == MediaTypes.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE

internal fun refOf(id: Long, mediaType: Int) = MediaRef(id, kindOf(mediaType))

internal fun IdType.toRef() = refOf(id, mediaType)

internal fun sourceOf(code: Int) = when (code) {
    SourceCodes.CAMERA -> MediaSource.CAMERA
    SourceCodes.KAKAO -> MediaSource.KAKAO
    SourceCodes.SCREENSHOT -> MediaSource.SCREENSHOT
    SourceCodes.DOWNLOAD -> MediaSource.DOWNLOAD
    else -> MediaSource.OTHER
}

internal fun motionOf(code: Int?) = when (code) {
    MotionCodes.JPEG_XMP -> MotionKind.JPEG_XMP
    MotionCodes.HEIC_SEFD -> MotionKind.HEIC_SEFD
    else -> MotionKind.NONE
}

/** 화면에 보이는 가로·세로(회전 90/270 이면 바꾼다). MediaStore WIDTH/HEIGHT 는 회전 전 값이다. */
private fun displaySize(width: Int?, height: Int?, orientation: Int?): Pair<Int, Int> {
    val w = width ?: 0
    val h = height ?: 0
    return if (orientation == 90 || orientation == 270) h to w else w to h
}

internal fun MediaRow.toItem(): MediaItem {
    val (w, h) = displaySize(width, height, orientation)
    return MediaItem(
        ref = refOf(id, mediaType),
        takenAt = sortKey,
        dayKey = dayKey,
        width = w,
        height = h,
        sizeBytes = sizeBytes ?: 0,
        durationMs = if (mediaType == MediaTypes.VIDEO) durationMs ?: 0 else null,
        isFavorite = isFavorite,
        source = sourceOf(source),
        mime = mime.orEmpty(),
        motion = motionOf(motionKind),
        isSent = isSent,
    )
}

internal fun MediaEntity.toItem(isSent: Boolean): MediaItem {
    val (w, h) = displaySize(width, height, orientation)
    return MediaItem(
        ref = refOf(id, mediaType),
        takenAt = sortKey,
        dayKey = dayKey,
        width = w,
        height = h,
        sizeBytes = sizeBytes ?: 0,
        durationMs = if (mediaType == MediaTypes.VIDEO) durationMs ?: 0 else null,
        isFavorite = isFavorite,
        source = sourceOf(source),
        mime = mime.orEmpty(),
        motion = motionOf(motionKind),
        isSent = isSent,
    )
}

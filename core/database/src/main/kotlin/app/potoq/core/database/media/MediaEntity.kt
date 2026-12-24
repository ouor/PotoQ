package app.potoq.core.database.media

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * MediaStore 미러 한 행(파생 데이터, ARCHITECTURE 4.2). 원천은 언제나 MediaStore 이고 앱은 원천을 바꾸지 않는다.
 * 쓰는 곳은 `:core:media` 동기화뿐이다(다른 모듈은 읽기만).
 *
 * 정수 코드는 저장 형식이라 바꾸지 않는다: [MediaTypes], [SourceCodes], [MotionCodes].
 */
@Entity(
    tableName = "media",
    indices = [
        Index(name = "media_sort", value = ["sort_key", "id"], orders = [Index.Order.DESC, Index.Order.DESC]),
        Index(name = "media_bucket_sort", value = ["bucket_id", "sort_key"], orders = [Index.Order.ASC, Index.Order.DESC]),
        Index(name = "media_type_sort", value = ["media_type", "sort_key"], orders = [Index.Order.ASC, Index.Order.DESC]),
        Index(name = "media_day", value = ["day_key"]),
        Index(name = "media_source", value = ["source", "sort_key"], orders = [Index.Order.ASC, Index.Order.DESC]),
        Index(name = "media_fav", value = ["is_favorite"]),
        Index(name = "media_added", value = ["date_added"]),
        Index(name = "media_sig_idx", value = ["media_sig"]),
        Index(name = "media_trash", value = ["is_trashed", "date_expires"]),
    ],
)
data class MediaEntity(
    /** MediaStore `_id`. */
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "volume_name") val volumeName: String,
    /** 볼륨이 빠지면(SD 카드 제거) 0. 행을 지우지 않아 사용자 데이터 연결이 남는다. */
    @ColumnInfo(name = "volume_present", defaultValue = "1") val volumePresent: Boolean = true,
    @ColumnInfo(name = "media_type") val mediaType: Int,
    val mime: String?,
    @ColumnInfo(name = "display_name") val displayName: String?,
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "bucket_id") val bucketId: Long?,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    /** epoch ms. MediaStore 에 없으면 null. */
    @ColumnInfo(name = "date_taken") val dateTaken: Long?,
    /** epoch **초**(MediaStore 그대로). */
    @ColumnInfo(name = "date_added") val dateAdded: Long?,
    /** epoch **초**(MediaStore 그대로). */
    @ColumnInfo(name = "date_modified") val dateModified: Long?,
    @ColumnInfo(name = "generation_modified") val generationModified: Long?,
    /** 정렬 키 epoch ms = `date_taken` 이 있으면 그것, 없으면 `date_added * 1000`. */
    @ColumnInfo(name = "sort_key") val sortKey: Long,
    /** 로컬 `yyyyMMdd`([app.potoq.core.common.time.DayKeys]). 시간대가 바뀌면 다시 계산. */
    @ColumnInfo(name = "day_key") val dayKey: Int,
    @ColumnInfo(name = "month_key") val monthKey: Int,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long?,
    val width: Int?,
    val height: Int?,
    val orientation: Int?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "is_favorite", defaultValue = "0") val isFavorite: Boolean = false,
    /**
     * 시스템 휴지통에 있음(`IS_TRASHED`). 휴지통 사진도 미러에 남겨 두어 되살렸을 때 분석 결과·사용자 데이터가 그대로다.
     * 라이브러리 조회는 언제나 `is_trashed = 0` 만 본다.
     */
    @ColumnInfo(name = "is_trashed", defaultValue = "0") val isTrashed: Boolean = false,
    /** 휴지통 만료 시각 epoch **초**(`DATE_EXPIRES`). 휴지통이 아니면 null. */
    @ColumnInfo(name = "date_expires") val dateExpires: Long? = null,
    val source: Int,
    @ColumnInfo(name = "screenshot_app") val screenshotApp: String?,
    /** null = 아직 판별 전. 판별 후 [MotionCodes]. */
    @ColumnInfo(name = "motion_kind") val motionKind: Int? = null,
    @ColumnInfo(name = "motion_offset") val motionOffset: Long? = null,
    @ColumnInfo(name = "motion_length") val motionLength: Long? = null,
    /** 위치(분석 단계에서 원본 EXIF 로 채움, 밖으로 나가지 않음). */
    @ColumnInfo(name = "lat_e7") val latE7: Int? = null,
    @ColumnInfo(name = "lon_e7") val lonE7: Int? = null,
    /** 사용자 데이터 재연결용 서명(4.1). [MediaSignatures]. */
    @ColumnInfo(name = "media_sig") val mediaSig: String,
)

/** `media.media_type` (MediaStore `MEDIA_TYPE_*` 값 그대로). */
object MediaTypes {
    const val IMAGE = 1
    const val VIDEO = 3
}

/** `media.source` 저장 코드. 순서(ordinal)에 기대지 않는다. */
object SourceCodes {
    const val OTHER = 0
    const val CAMERA = 1
    const val KAKAO = 2
    const val SCREENSHOT = 3
    const val DOWNLOAD = 4
}

/** `media.motion_kind` 저장 코드. */
object MotionCodes {
    const val NONE = 0
    const val JPEG_XMP = 1
    const val HEIC_SEFD = 2
}

/**
 * 볼륨별 증분 동기화 기준(ARCHITECTURE 2.6 r2).
 * [version] 이 바뀌면 그 볼륨 전체 재동기화, 같으면 `GENERATION_MODIFIED > generation` 만.
 * [zoneId] 는 `day_key` 를 계산한 시간대 — 기기 시간대가 바뀌면 날짜 키를 다시 계산한다.
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey @ColumnInfo(name = "volume_name") val volumeName: String,
    val version: String,
    val generation: Long,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
    @ColumnInfo(name = "zone_id") val zoneId: String,
)

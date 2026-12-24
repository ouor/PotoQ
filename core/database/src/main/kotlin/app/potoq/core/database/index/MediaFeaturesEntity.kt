package app.potoq.core.database.index

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.potoq.core.database.media.MediaEntity

/**
 * 분석 단계 결과(파생, 소유: 코어 A — ARCHITECTURE r3). 품질(지각 해시·선명도·밝기)·글자성·분류.
 * DB v1 초안은 코어 B 가 4.2 초안의 결과 열로 넣었다. 열 추가·변경은 코어 A 가 이 파일을 고치고 코어 B 가 리뷰한다.
 *
 * [category] 는 [app.potoq.core.database.CategoryCodes]. 라이브러리 조건(사진만·영수증 칩·분류 앨범)이 이 열을 읽는다.
 */
@Entity(
    tableName = "media_features",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(name = "media_features_category", value = ["category"])],
)
data class MediaFeaturesEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    val dhash: Long? = null,
    val sharpness: Float? = null,
    @ColumnInfo(name = "luma_mean") val lumaMean: Float? = null,
    @ColumnInfo(name = "luma_std") val lumaStd: Float? = null,
    /** 글자성(OCR 대상 선정). */
    @ColumnInfo(name = "text_score") val textScore: Float? = null,
    val category: Int? = null,
    @ColumnInfo(name = "category_score") val categoryScore: Float? = null,
    /**
     * 원본 EXIF 위치를 읽은 판(null = 아직). 읽은 값은 [geoLatE7]/[geoLonE7](위치 없음이면 null)에 두고 `media.lat_e7/lon_e7` 에도 쓴다.
     * 여기 따로 두는 까닭: 미러 동기화가 media 행을 새로 써도 다시 읽지 않고 되살릴 수 있게.
     */
    @ColumnInfo(name = "geo_ver") val geoVer: Int? = null,
    @ColumnInfo(name = "geo_lat_e7") val geoLatE7: Int? = null,
    @ColumnInfo(name = "geo_lon_e7") val geoLonE7: Int? = null,
)

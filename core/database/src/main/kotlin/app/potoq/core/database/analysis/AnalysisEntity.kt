package app.potoq.core.database.analysis

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.potoq.core.database.media.MediaEntity

/**
 * 분석 단계 장부(파생, 소유: 코어 C — ARCHITECTURE r3). 단계 **결과**는 여기 두지 않는다(`media_features` 등 코어 A 테이블).
 * DB v1 초안은 코어 B 가 4.2 초안에서 결과 열을 뺀 형태로 넣었다. 열 추가·변경은 코어 C 가 이 파일을 고치고 코어 B 가 리뷰한다.
 *
 * [contentSig] = 크기 + date_modified. 미러의 값과 다르면 엔진이 이 행을 초기화한다.
 */
@Entity(
    tableName = "analysis",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(name = "analysis_embed", value = ["embed_ver"]),
        Index(name = "analysis_ocr", value = ["ocr_state", "ocr_ver"]),
    ],
)
data class AnalysisEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "content_sig") val contentSig: String,
    @ColumnInfo(name = "embed_ver", defaultValue = "0") val embedVer: Int = 0,
    /** 0 none, 1 npu, 2 cpu. */
    @ColumnInfo(name = "embed_backend") val embedBackend: Int? = null,
    @ColumnInfo(name = "quality_ver", defaultValue = "0") val qualityVer: Int = 0,
    @ColumnInfo(name = "ocr_ver", defaultValue = "0") val ocrVer: Int = 0,
    /** skipped/pending/done/failed (코드는 코어 C). */
    @ColumnInfo(name = "ocr_state") val ocrState: Int? = null,
    @ColumnInfo(name = "category_ver", defaultValue = "0") val categoryVer: Int = 0,
    @ColumnInfo(name = "fail_count", defaultValue = "0") val failCount: Int = 0,
    @ColumnInfo(name = "updated_at") val updatedAt: Long? = null,
)

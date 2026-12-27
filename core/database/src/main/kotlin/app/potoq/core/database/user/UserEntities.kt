package app.potoq.core.database.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * 사용자 데이터(ARCHITECTURE 4.1): 사용자가 만든 것이라 다시 만들 수 없다.
 * - 어떤 마이그레이션에서도 DROP·파괴적 변경 금지.
 * - 사진을 가리킬 때는 `media_id` + `media_sig` 를 함께 저장한다(`media` 로의 FK 없음: 미러 행이 잠시 사라져도
 *   사용자 데이터는 남아야 하고, id 가 바뀌면 서명으로 다시 잇는다 — UserDataDao.relink).
 */

/** `album.type` 저장 코드. */
object AlbumTypes {
    const val USER = 1
    const val SMART = 2
    const val PLACE = 3
    const val CATEGORY = 4
}

/** `album_item.origin`. */
object AlbumOrigins {
    const val USER = 1
    const val AUTO = 2
}

/**
 * 저장된 앨범: 내 앨범(USER), 검색 저장(SMART), 장소(PLACE), 분류(CATEGORY, DB 생성 때 5개를 넣는다).
 * [queryJson]: SMART = 검색어+조건, PLACE = 중심·반경, CATEGORY = 분류 코드(`Category.name`).
 */
@Entity(tableName = "album", indices = [Index(name = "album_type", value = ["type"])])
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val name: String,
    @ColumnInfo(name = "cover_media_id") val coverMediaId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "is_protected", defaultValue = "0") val isProtected: Boolean = false,
    @ColumnInfo(name = "is_archived", defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(name = "query_json") val queryJson: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int? = null,
)

/** 앨범 항목. 자동 앨범(SMART/PLACE/CATEGORY)도 `origin=AUTO` 로 물질화한다(4.2). */
@Entity(
    tableName = "album_item",
    primaryKeys = ["album_id", "media_id"],
    foreignKeys = [ForeignKey(entity = AlbumEntity::class, parentColumns = ["id"], childColumns = ["album_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(name = "album_item_media", value = ["media_id"])],
)
data class AlbumItemEntity(
    @ColumnInfo(name = "album_id") val albumId: Long,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    val origin: Int,
)

/** 자동 앨범에서 사용자가 뺀 사진(S-09, A-03). 다시 넣지 않는다. */
@Entity(
    tableName = "album_exclusion",
    primaryKeys = ["album_id", "media_id"],
    foreignKeys = [ForeignKey(entity = AlbumEntity::class, parentColumns = ["id"], childColumns = ["album_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(name = "album_exclusion_media", value = ["media_id"])],
)
data class AlbumExclusionEntity(
    @ColumnInfo(name = "album_id") val albumId: Long,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
)

/** 분류 사용자 수정(A-03). [included] = true 넣기, false "이 분류 아님". 분석 결과보다 우선. */
@Entity(
    tableName = "category_override",
    primaryKeys = ["media_id", "category"],
    indices = [Index(name = "category_override_cat", value = ["category", "included"])],
)
data class CategoryOverrideEntity(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    /** [app.potoq.core.database.CategoryCodes]. */
    val category: Int,
    val included: Boolean,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
)

/**
 * 폴더(버킷) 단위 보호·보관(A-09, A-10), 분석 제외(v2, 0.9.0).
 * [analysisExcluded]: 그 폴더 사진은 분석하지 않는다. 결과는 지우지 않고 읽을 때 숨긴다(0.9.2: 큐·진행률·찾기·비슷한 사진·정리 묶음·분류 앨범).
 * 목록에서는 `MediaSurface.hidesAnalysisExcluded` 인 곳(사진 탭 0.9.3, 찾기)에서 숨고, 폴더·내 앨범 등 앨범 안과 그 뷰어에서는 보인다.
 */
@Entity(tableName = "folder_attr")
data class FolderAttrEntity(
    @PrimaryKey @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "is_protected", defaultValue = "0") val isProtected: Boolean = false,
    @ColumnInfo(name = "is_archived", defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(name = "analysis_excluded", defaultValue = "0") val analysisExcluded: Boolean = false,
)

/** 사진 한 장의 앱 안 표시: 보관(L-16), 메모(L-18). */
@Entity(tableName = "media_flag", indices = [Index(name = "media_flag_archived", value = ["is_archived"])])
data class MediaFlagEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
    @ColumnInfo(name = "is_archived", defaultValue = "0") val isArchived: Boolean = false,
    val memo: String? = null,
    @ColumnInfo(name = "memo_updated_at") val memoUpdatedAt: Long? = null,
)

/** 바구니(B-01, B-02). [position] 오름차순이 표시·공유·PDF 순서. */
@Entity(tableName = "basket_item", indices = [Index(name = "basket_position", value = ["position"])])
data class BasketItemEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
    val position: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/** 보낸 기록(B-06). */
@Entity(
    tableName = "sent_record",
    indices = [Index(name = "sent_media", value = ["media_id"]), Index(name = "sent_at_idx", value = ["sent_at"])],
)
data class SentRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_sig") val mediaSig: String?,
    @ColumnInfo(name = "target_package") val targetPackage: String,
    @ColumnInfo(name = "target_label") val targetLabel: String,
    @ColumnInfo(name = "sent_at") val sentAt: Long,
)

/** 최근 검색어(S-08, 최근 10개 유지). DAO 는 코어 A(SearchRepository)가 `…database.index` 에 둔다. */
@Entity(tableName = "search_history", indices = [Index(name = "search_history_used", value = ["used_at"])])
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    @ColumnInfo(name = "chips_json") val chipsJson: String?,
    @ColumnInfo(name = "used_at") val usedAt: Long,
)

/** 고르기 진행(O-04). DAO 는 정리 담당이 둔다. */
@Entity(tableName = "pick_progress")
data class PickProgressEntity(
    @PrimaryKey @ColumnInfo(name = "group_id") val groupId: Long,
    val cursor: Int,
    @ColumnInfo(name = "decisions_json") val decisionsJson: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

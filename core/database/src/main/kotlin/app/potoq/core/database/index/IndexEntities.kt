package app.potoq.core.database.index

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import app.potoq.core.database.media.MediaEntity

/*
 * 코어 A 소유 테이블(ARCHITECTURE 4.2, 파생 데이터 — 지우고 다시 만들 수 있다). 스키마 리뷰: 코어 B.
 * 규칙 문서: docs/dev/core-a/SCHEMA.md
 */

/**
 * 벡터 파일(`noBackupFilesDir/index/vectors.i8`) 행 번호 ↔ 사진·장면. 동영상은 장면마다 한 행([frame] 0..2).
 * [backend] = 1 NPU, 2 CPU(NPU 가 돌아오면 CPU 벡터를 다시 만든다, 2.1).
 * media 행이 지워지면 함께 지워진다(벡터 파일의 slot 은 다음 열기 때 빈칸으로 돌린다).
 */
@Entity(
    tableName = "vector_slot",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(name = "vector_slot_media", value = ["media_id", "frame"], unique = true)],
)
data class VectorSlotEntity(
    @PrimaryKey val slot: Int,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(defaultValue = "0") val frame: Int = 0,
    val backend: Int,
)

/** OCR 결과. [norm] = 검색 정규화 문자열(TextNormalizer), [linesJson] = 줄 텍스트+박스(뷰어 글자 표시). */
@Entity(
    tableName = "ocr_text",
    foreignKeys = [ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.CASCADE)],
)
data class OcrTextEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    val raw: String,
    val norm: String,
    @ColumnInfo(name = "lines_json") val linesJson: String,
    @ColumnInfo(name = "engine_ver") val engineVer: Int,
)

/**
 * 글자 색인(2글자 조각, ARCHITECTURE 2.5). [grams] = 정규화 문자열의 연속 2글자를 공백으로 이은 것.
 * [kind] = 1 OCR(지금은 OCR 만 색인한다. 메모·파일명은 짧아서 정규화 문자열을 바로 훑는다).
 * rowid = media_id·8 + kind([IndexDao.ftsRowId]) → rowid 로 지운다. FTS 표는 외래 키가 없으므로
 * 사진이 지워지면 분석 단계 forget()(MediaChangeEvents 지운 id)이 지운다.
 */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, notIndexed = ["media_id", "kind"])
@Entity(tableName = "search_fts")
data class SearchFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val grams: String,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val kind: Int,
)

/**
 * 정리 묶음(O-02 비슷한 컷, O-06 중복). [kind] 1 BURST, 2 DUPLICATE. [bestMediaId] = 추천(선명·화소·용량).
 * 날짜 구간 단위로 지우고 다시 만든다([dayKey]).
 */
@Entity(tableName = "similar_group", indices = [Index(name = "similar_group_kind_day", value = ["kind", "day_key"])])
data class SimilarGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: Int,
    @ColumnInfo(name = "day_key") val dayKey: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "best_media_id") val bestMediaId: Long,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    val count: Int,
    val ver: Int,
)

@Entity(
    tableName = "similar_member",
    primaryKeys = ["group_id", "media_id"],
    foreignKeys = [
        ForeignKey(entity = SimilarGroupEntity::class, parentColumns = ["id"], childColumns = ["group_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(name = "similar_member_media", value = ["media_id"])],
)
data class SimilarMemberEntity(
    @ColumnInfo(name = "group_id") val groupId: Long,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val score: Float,
    val position: Int,
)

/**
 * 장소 묶음(A-06 장소 앨범 제안). 위치 있는 사진을 반경 [radiusM] 안으로 묶은 것. 중심 [latE7]/[lonE7].
 * 다시 계산해도 같은 장소면 [id]·[state]·[albumId] 를 이어 받는다.
 * [state]: [PlaceStates]. [albumId] = 받아들여 만든 PLACE 앨범(B 의 `album.id`, FK 없음 — 앨범을 지우면 B 가 비운다).
 * 묶음 사진은 따로 저장하지 않는다: 중심·반경 안의 보이는 사진(장소 앨범 물질화와 같은 규칙).
 */
@Entity(tableName = "place_cluster")
data class PlaceClusterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "lat_e7") val latE7: Int,
    @ColumnInfo(name = "lon_e7") val lonE7: Int,
    @ColumnInfo(name = "radius_m") val radiusM: Int,
    val count: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    val state: Int,
    @ColumnInfo(name = "album_id") val albumId: Long? = null,
)

/** `place_cluster.state`. */
object PlaceStates {
    const val NEW = 0

    /** "다시 보지 않기". */
    const val DISMISSED = 1

    /** 이름 붙여 장소 앨범이 됨. */
    const val ACCEPTED = 2

    /** "나중에": 다음 계산에서 사진 수가 늘면 NEW 로 돌아온다. */
    const val LATER = 3
}

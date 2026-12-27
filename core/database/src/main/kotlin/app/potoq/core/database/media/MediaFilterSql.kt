package app.potoq.core.database.media

import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.AlbumId
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.Category
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaSource
import app.potoq.core.model.SentFilter

/**
 * 앨범 범위. 저장된 앨범(`AlbumId.Stored`)은 종류에 따라 물질화된 항목 또는 분류 조건이 되므로
 * 리포지토리가 먼저 종류를 확인해 이 값으로 바꿔 넘긴다.
 */
sealed interface AlbumScope {
    /**
     * `album_item` 에 든 사진(내 앨범, 물질화된 자동·장소 앨범).
     * [hideExcludedAuto] = 검색 저장 앨범(SMART): 자동으로 들어간 항목 중 분석 제외 폴더 사진은 숨긴다(직접 넣은 항목은 그대로, 0.9.2).
     */
    data class Items(val albumId: Long, val hideExcludedAuto: Boolean = false) : AlbumScope

    /** 분류 앨범: 분석 결과(분석 제외 폴더 사진은 숨김, 0.9.2) + 사용자 수정. */
    data class OfCategory(val category: Category) : AlbumScope

    data class Folder(val bucketId: Long) : AlbumScope

    data object Favorites : AlbumScope

    data object Videos : AlbumScope

    /** 최근 추가(30일, `date_added` 기준). [sinceEpochSec] 은 호출 쪽이 계산(시각 주입). */
    data class RecentlyAdded(val sinceEpochSec: Long) : AlbumScope

    data object Archive : AlbumScope

    /** 없는 앨범: 결과 없음. */
    data object Nothing : AlbumScope

    companion object {
        /**
         * [AlbumId] → 범위. [stored] = [id] 가 저장된 앨범이면 그 행(없으면 null), [recentSinceEpochSec] = 최근 추가 하한.
         * 리포지토리(`AlbumScopes`)와 필터 규칙 계약 시험이 같이 쓴다.
         */
        fun of(id: AlbumId?, stored: AlbumEntity?, recentSinceEpochSec: Long): AlbumScope? = when (id) {
            null -> null
            is AlbumId.Folder -> Folder(id.bucketId)
            is AlbumId.Basic -> when (id.kind) {
                BasicAlbum.FAVORITES -> Favorites
                BasicAlbum.VIDEOS -> Videos
                BasicAlbum.RECENT -> RecentlyAdded(recentSinceEpochSec)
                BasicAlbum.ARCHIVE -> Archive
            }
            is AlbumId.Stored -> when {
                stored == null -> Nothing
                stored.type == AlbumTypes.CATEGORY ->
                    stored.queryJson?.toIntOrNull()?.let(CategoryCodes::toCategory)?.let { OfCategory(it) } ?: Nothing
                // 검색 저장 앨범: 자동 항목 중 분석 제외 폴더 사진은 숨긴다(0.9.2).
                stored.type == AlbumTypes.SMART -> Items(stored.id, hideExcludedAuto = true)
                else -> Items(stored.id)
            }
        }
    }
}

/**
 * WHERE 절과 인자. 테이블 별칭은 언제나 `m`(= media).
 * [tables] 는 이 조건이 읽는 테이블 전부다. 무효화 구독은 손으로 적은 목록 대신 이것을 쓴다(조각을 더하면 함께 늘어난다).
 */
class SqlWhere(val clause: String, val args: List<Any>, val tables: Set<String>)

/**
 * [MediaFilter] → SQL 조건(ARCHITECTURE 4.2 보관·보호 판정, PRD L-15/L-16/S-05/S-12).
 * 레이아웃 집계·페이지 조회·indexOf·refsInDay 가 모두 이 한 곳을 쓰므로 서로 어긋나지 않는다.
 */
object MediaFilterSql {

    /** 라이브러리에 보이는 행: 볼륨이 있고 휴지통이 아님. */
    const val VISIBLE = "m.volume_present = 1 AND m.is_trashed = 0"

    /** 보관 판정: 사진 표시, 보관 폴더, 보관 앨범 소속. */
    const val ARCHIVED =
        "(EXISTS(SELECT 1 FROM media_flag f WHERE f.media_id = m.id AND f.is_archived = 1)" +
            " OR EXISTS(SELECT 1 FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id AND fa.is_archived = 1)" +
            " OR EXISTS(SELECT 1 FROM album_item ai JOIN album a ON a.id = ai.album_id WHERE ai.media_id = m.id AND a.is_archived = 1))"

    /** 보호 판정: 보호 폴더, 보호 앨범 소속, 보호 분류(영수증·서류 기본 보호 — 분류 앨범 행의 is_protected). */
    val PROTECTED: String =
        "(EXISTS(SELECT 1 FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id AND fa.is_protected = 1)" +
            " OR EXISTS(SELECT 1 FROM album_item ai JOIN album a ON a.id = ai.album_id WHERE ai.media_id = m.id AND a.is_protected = 1)" +
            " OR EXISTS(SELECT 1 FROM album a WHERE a.type = 4 AND a.is_protected = 1 AND " + categoryOf("CAST(a.query_json AS INTEGER)") + "))"

    /**
     * 분석할 폴더(0.9.2 "숨기고 지우지 않는다"): 분석 제외 폴더(`folder_attr.analysis_excluded`)가 아닌 사진.
     * 분석 결과를 읽는 곳(찾기·비슷한 사진·정리·분류·검색 저장 앨범)과 분석 큐·진행률이 모두 이 한 조각을 쓴다.
     * 결과는 지우지 않으므로 다시 켜면 바로 다시 보인다. 목록에서는 [MediaSurface.hidesAnalysisExcluded] 인 곳(사진 탭·찾기)이 쓰고,
     * 앨범 안(폴더·내 앨범·기본 앨범)과 그 뷰어는 쓰지 않는다(분류·검색 저장 앨범은 범위가 따로 더한다).
     */
    const val ANALYZED_FOLDER =
        "NOT EXISTS(SELECT 1 FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id AND fa.analysis_excluded = 1)"

    /** 분석 결과 화면에 보이는 행: [VISIBLE] + [ANALYZED_FOLDER]. */
    const val ANALYSIS_VISIBLE = "$VISIBLE AND $ANALYZED_FOLDER"

    /** 보낸 기록 있음. */
    const val SENT = "EXISTS(SELECT 1 FROM sent_record s WHERE s.media_id = m.id)"

    /**
     * 분류 소속(사용자 수정이 우선): 넣기 수정이 있거나, 분석 결과가 그 분류이고 빼기 수정이 없다.
     * [analyzedOnly] = 분석 결과 쪽은 분석 제외 폴더 사진을 빼고 본다(분류 앨범). 보호 판정([PROTECTED])은 빼지 않는다.
     */
    fun categoryOf(codeExpr: String, analyzedOnly: Boolean = false): String =
        "(EXISTS(SELECT 1 FROM category_override co WHERE co.media_id = m.id AND co.category = $codeExpr AND co.included = 1)" +
            " OR (EXISTS(SELECT 1 FROM media_features mf WHERE mf.media_id = m.id AND mf.category = $codeExpr)" +
            (if (analyzedOnly) " AND $ANALYZED_FOLDER" else "") +
            " AND NOT EXISTS(SELECT 1 FROM category_override co WHERE co.media_id = m.id AND co.category = $codeExpr AND co.included = 0)))"

    fun category(category: Category, analyzedOnly: Boolean = false): String =
        categoryOf(CategoryCodes.of(category).toString(), analyzedOnly)

    fun sourceCode(source: MediaSource): Int = when (source) {
        MediaSource.CAMERA -> SourceCodes.CAMERA
        MediaSource.KAKAO -> SourceCodes.KAKAO
        MediaSource.SCREENSHOT -> SourceCodes.SCREENSHOT
        MediaSource.DOWNLOAD -> SourceCodes.DOWNLOAD
        MediaSource.OTHER -> SourceCodes.OTHER
    }

    /**
     * 목록 조건 = 보이는 행 + 보여 주는 곳 규칙([MediaFilter.surface]) + 조건 칩 + 앨범 범위([scope]).
     * 보관·분석 제외 폴더 숨김은 [MediaSurface] 의 두 값만 본다(범위 유무로 추측하지 않는다).
     */
    fun where(filter: MediaFilter, scope: AlbumScope?): SqlWhere {
        // 앨범을 고른 조건에 범위를 빠뜨리면 라이브러리 전체가 나온다(0.9.3 전 앨범 안 검색 버그). 범위는 AlbumScope.of 로 푼다.
        require(filter.album == null || scope != null) { "filter.album=${filter.album} needs its AlbumScope" }
        val parts = ArrayList<String>()
        val args = ArrayList<Any>()
        val tables = HashSet<String>(VISIBLE_TABLES)
        parts += VISIBLE
        if (filter.surface.hidesArchived) {
            parts += "NOT $ARCHIVED"
            tables += ARCHIVED_TABLES
        }
        if (filter.surface.hidesAnalysisExcluded) {
            parts += ANALYZED_FOLDER
            tables += ANALYZED_FOLDER_TABLES
        }

        filter.period?.let {
            parts += "m.sort_key >= ? AND m.sort_key < ?"
            args += it.startMs
            args += it.endMsExclusive
        }
        if (filter.kinds.isNotEmpty()) {
            parts += filter.kinds.joinToString(" OR ", "(", ")") { kind ->
                when (kind) {
                    KindChip.PHOTO -> "(m.media_type = ${MediaTypes.IMAGE} AND m.source != ${SourceCodes.SCREENSHOT})"
                    KindChip.VIDEO -> "m.media_type = ${MediaTypes.VIDEO}"
                    KindChip.SCREENSHOT -> "m.source = ${SourceCodes.SCREENSHOT}"
                    KindChip.RECEIPT_DOCUMENT, KindChip.SLIDE_NOTE, KindChip.CHAT_CAPTURE, KindChip.SHOPPING_CAPTURE ->
                        category(kind.category!!).also { tables += CATEGORY_TABLES }
                }
            }
        }
        if (filter.sources.isNotEmpty()) {
            parts += filter.sources.map(::sourceCode).sorted().joinToString(",", "m.source IN (", ")")
        }
        if (filter.screenshotApps.isNotEmpty()) {
            parts += filter.screenshotApps.joinToString(",", "m.screenshot_app IN (", ")") { "?" }
            args.addAll(filter.screenshotApps.sorted())
        }
        when (filter.sent) {
            SentFilter.ANY -> Unit
            SentFilter.SENT -> { parts += SENT; tables += SENT_TABLES }
            SentFilter.NOT_SENT -> { parts += "NOT $SENT"; tables += SENT_TABLES }
        }
        if (filter.photosOnly) {
            parts += "m.source != ${SourceCodes.SCREENSHOT} AND NOT ${category(Category.RECEIPT_DOCUMENT)}"
            tables += CATEGORY_TABLES
        }
        when (scope) {
            null -> Unit
            is AlbumScope.Items -> {
                if (scope.hideExcludedAuto) {
                    parts += "EXISTS(SELECT 1 FROM album_item ai WHERE ai.album_id = ? AND ai.media_id = m.id" +
                        " AND (ai.origin = ${AlbumOrigins.USER} OR $ANALYZED_FOLDER))"
                    tables += ANALYZED_FOLDER_TABLES
                } else {
                    parts += "EXISTS(SELECT 1 FROM album_item ai WHERE ai.album_id = ? AND ai.media_id = m.id)"
                }
                args += scope.albumId
                tables += "album_item"
            }
            is AlbumScope.OfCategory -> {
                parts += category(scope.category, analyzedOnly = true)
                tables += CATEGORY_TABLES + ANALYZED_FOLDER_TABLES
            }
            is AlbumScope.Folder -> {
                parts += "m.bucket_id = ?"
                args += scope.bucketId
            }
            AlbumScope.Favorites -> parts += "m.is_favorite = 1"
            AlbumScope.Videos -> parts += "m.media_type = ${MediaTypes.VIDEO}"
            is AlbumScope.RecentlyAdded -> {
                parts += "m.date_added >= ?"
                args += scope.sinceEpochSec
            }
            AlbumScope.Archive -> {
                parts += ARCHIVED
                tables += ARCHIVED_TABLES
            }
            AlbumScope.Nothing -> parts += "0"
        }
        return SqlWhere(parts.joinToString(" AND "), args, tables)
    }

    /** 조각별로 읽는 테이블. 아래 SQL 조각을 고치면 여기도 고친다(MediaFilterSqlTest 가 대조한다). */
    val VISIBLE_TABLES = setOf("media")
    val ARCHIVED_TABLES = setOf("media_flag", "folder_attr", "album_item", "album")
    val CATEGORY_TABLES = setOf("category_override", "media_features")
    val SENT_TABLES = setOf("sent_record")
    val ANALYZED_FOLDER_TABLES = setOf("folder_attr")

    /** [ROW_COLUMNS] 가 읽는 테이블. */
    val ROW_TABLES = VISIBLE_TABLES + SENT_TABLES

    /** 그리드·뷰어가 쓰는 열(= [MediaRow]). */
    const val ROW_COLUMNS =
        "m.id, m.media_type, m.sort_key, m.day_key, m.width, m.height, m.orientation, m.size_bytes, m.duration_ms," +
            " m.is_favorite, m.source, m.mime, m.motion_kind, $SENT AS is_sent"

    /** 표시 순서. `media_sort` 색인과 같다. */
    const val ORDER = "m.sort_key DESC, m.id DESC"
}

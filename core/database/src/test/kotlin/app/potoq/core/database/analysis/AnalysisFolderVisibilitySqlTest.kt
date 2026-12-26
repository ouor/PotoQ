package app.potoq.core.database.analysis

import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.index.COVERAGE_SQL
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.Category
import app.potoq.core.model.MediaFilter
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * 0.9.2 "숨기고 지우지 않는다": 분석 제외는 `folder_attr.analysis_excluded` 표시뿐이고, 분석 결과를 읽는 SQL 조각이 읽을 때 숨긴다.
 * 내보낸 Room 스키마(schemas/…/2.json)로 만든 실제 SQLite(JDBC)에서 앱과 같은 SQL 상수·조각을 돌린다.
 *
 * 사진: 폴더 1 = 1, 2 · 폴더 2 = 3, 4(분석 끝), 5(한 번도 분석 안 함).
 */
class AnalysisFolderVisibilitySqlTest {
    private lateinit var db: Connection
    private val receipt = CategoryCodes.of(Category.RECEIPT_DOCUMENT)

    @Before fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { st ->
            schemaSql().forEach(st::execute)
            st.execute("PRAGMA foreign_keys = ON")
        }
        listOf(1L to 1L, 2L to 1L, 3L to 2L, 4L to 2L, 5L to 2L).forEach { (id, bucket) ->
            exec(
                "INSERT INTO media(id, volume_name, media_type, bucket_id, sort_key, day_key, month_key, source, media_sig) " +
                    "VALUES($id, 'external_primary', 1, $bucket, ${1000 + id}, 20261226, 202612, 0, 's$id')",
            )
        }
        for (id in 1L..4L) {
            exec("INSERT INTO analysis(media_id, content_sig, embed_ver, quality_ver, ocr_ver, classify_ver) VALUES($id, 'c', 1, 1, 1, 1)")
            exec("INSERT INTO vector_slot(slot, media_id, frame, backend) VALUES(${id - 1}, $id, 0, 1)")
            exec("INSERT INTO media_features(media_id, sharpness, category) VALUES($id, 0.0001, ${if (id % 2 == 0L) receipt else 0})")
            exec("INSERT INTO ocr_text(media_id, raw, norm, lines_json, engine_ver) VALUES($id, '영수증', '영수증', '[]', 1)")
            exec("INSERT INTO search_fts(grams, media_id, kind) VALUES('영수 수증', $id, 1)")
        }
        exec("INSERT INTO similar_group(id, kind, day_key, start_ms, end_ms, best_media_id, total_bytes, count, ver) VALUES(7, 1, 20261226, 0, 0, 3, 0, 4, 1)")
        for (id in 1L..4L) exec("INSERT INTO similar_member(group_id, media_id, score, position) VALUES(7, $id, 1.0, $id)")
        // 검색 저장 앨범 10: 자동 1·3, 직접 넣은 4. 분류 앨범의 직접 넣기: 5 를 영수증으로.
        exec("INSERT INTO album(id, type, name, created_at, updated_at) VALUES(10, ${AlbumTypes.SMART}, 'smart', 0, 0)")
        exec("INSERT INTO album_item(album_id, media_id, added_at, origin) VALUES(10, 1, 0, ${AlbumOrigins.AUTO}), (10, 3, 0, ${AlbumOrigins.AUTO}), (10, 4, 0, ${AlbumOrigins.USER})")
        exec("INSERT INTO category_override(media_id, category, included) VALUES(5, $receipt, 1)")
        exec("INSERT INTO folder_attr(bucket_id, is_protected) VALUES(2, 1)")
    }

    @After fun tearDown() = db.close()

    /** (a) 끄기는 표시만 바꾼다: 장부·벡터·OCR·FTS·품질/분류·묶음 행, 폴더 보호 값이 모두 그대로. */
    @Test fun excludingKeepsLedgerAndStageOutputs() {
        val before = outputCounts()
        setExcluded(2, true)
        assertThat(outputCounts()).isEqualTo(before)
        assertThat(ids("SELECT bucket_id AS id FROM folder_attr WHERE is_protected = 1 AND analysis_excluded = 1")).containsExactly(2L)
        setExcluded(2, false)
        assertThat(outputCounts()).isEqualTo(before)
    }

    /** 큐·진행률: 끄면 분모에서 빠지고, 다시 켜면 분석했던 3·4 는 끝난 그대로, 5 만 남은 일. */
    @Test fun reincludeQueuesOnlyNeverAnalyzed() {
        setExcluded(2, true)
        assertThat(progress()).isEqualTo(Progress(total = 2, embedDone = 2, pending = 0))
        setExcluded(2, false)
        assertThat(progress()).isEqualTo(Progress(total = 5, embedDone = 4, pending = 1))
    }

    /** (b) 찾기 범위(말로 찾기 허용 집합·글자 찾기 FTS·조건만 찾기)가 제외 폴더를 숨기고, 다시 켜면 그대로 돌아온다. 사진 탭은 그대로. */
    @Test fun searchScopeHidesExcludedAndRestores() {
        val search = MediaFilterSql.where(MediaFilter(), null, analysisView = true)
        assertThat(search.tables).contains("folder_attr") // 체크를 바꾸면 열린 찾기 결과가 다시 계산된다
        val fts = { w: app.potoq.core.database.media.SqlWhere ->
            ids(
                "SELECT m.id AS id FROM search_fts f JOIN ocr_text o ON o.media_id = f.media_id JOIN media m ON m.id = f.media_id " +
                    "WHERE f.grams MATCH '영수' AND f.kind = 1 AND ${w.clause} ORDER BY m.sort_key DESC",
            )
        }
        setExcluded(2, true)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${search.clause}")).containsExactly(1L, 2L)
        assertThat(fts(search)).containsExactly(2L, 1L).inOrder()
        // 0.9.3: 사진 탭도 숨긴다. 폴더 앨범 안에서는 보인다.
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${MediaFilterSql.where(MediaFilter(), null).clause}")).containsExactly(1L, 2L)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${MediaFilterSql.where(MediaFilter(includeArchived = true), app.potoq.core.database.media.AlbumScope.Folder(2)).clause}", listOf(2L))).isNotEmpty()
        assertThat(coverage()).isEqualTo(2 to 2)

        setExcluded(2, false)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${search.clause}")).containsExactly(1L, 2L, 3L, 4L, 5L)
        assertThat(fts(search)).containsExactly(4L, 3L, 2L, 1L).inOrder()
        assertThat(coverage()).isEqualTo(4 to 5)
    }

    /** 분류 앨범: 분석 결과(4)는 숨기고, 사용자가 직접 넣은 것(5)은 그대로. 보호 판정은 숨김과 무관. */
    @Test fun categoryAlbumHidesAnalysisMembershipOnly() {
        val w = MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.OfCategory(Category.RECEIPT_DOCUMENT))
        assertThat(w.tables).contains("folder_attr")
        setExcluded(2, true)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${w.clause}", w.args)).containsExactly(2L, 5L)
        // 보호 판정(PROTECTED)이 쓰는 숨기지 않는 조건은 제외 폴더의 영수증(4)도 그대로 본다.
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${MediaFilterSql.category(Category.RECEIPT_DOCUMENT)}")).containsExactly(2L, 4L, 5L)
        setExcluded(2, false)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${w.clause}", w.args)).containsExactly(2L, 4L, 5L)
    }

    /** 검색 저장 앨범: 자동 항목 3 은 숨기고, 직접 넣은 4 는 그대로. 물질화 행은 지우지 않으므로 다시 켜면 바로. */
    @Test fun smartAlbumHidesExcludedAutoItems() {
        val w = MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.Items(10, hideExcludedAuto = true))
        assertThat(w.tables).contains("folder_attr")
        setExcluded(2, true)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${w.clause}", w.args)).containsExactly(1L, 4L)
        val plain = MediaFilterSql.where(MediaFilter(includeArchived = true), AlbumScope.Items(10))
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${plain.clause}", plain.args)).containsExactly(1L, 3L, 4L)
        setExcluded(2, false)
        assertThat(ids("SELECT m.id AS id FROM media m WHERE ${w.clause}", w.args)).containsExactly(1L, 3L, 4L)
    }

    /** 정리 묶음·흐림 목록이 쓰는 조각([MediaFilterSql.ANALYSIS_VISIBLE]): 묶음 구성원과 흐림 후보에서 제외 폴더를 뺀다. */
    @Test fun cleanupMembersAndBlurryHideExcluded() {
        val members = { ids("SELECT m.id AS id FROM similar_member sm JOIN media m ON m.id = sm.media_id WHERE sm.group_id = 7 AND ${MediaFilterSql.ANALYSIS_VISIBLE}") }
        val blurry = {
            ids("SELECT m.id AS id FROM media m WHERE ${MediaFilterSql.ANALYSIS_VISIBLE} AND EXISTS(SELECT 1 FROM media_features f WHERE f.media_id = m.id AND f.sharpness < 0.0015)")
        }
        setExcluded(2, true)
        assertThat(members()).containsExactly(1L, 2L)
        assertThat(blurry()).containsExactly(1L, 2L)
        setExcluded(2, false)
        assertThat(members()).containsExactly(1L, 2L, 3L, 4L)
        assertThat(blurry()).containsExactly(1L, 2L, 3L, 4L)
    }

    // ---- 도움 ----

    private data class Progress(val total: Int, val embedDone: Int, val pending: Int)

    private fun progress(): Progress = db.createStatement().use { st ->
        st.executeQuery(bind(PROGRESS_SQL, mapOf("embed" to 1, "quality" to 1, "ocr" to 1, "classify" to 1, "maxFailures" to 3))).use { r ->
            r.next()
            Progress(r.getInt("total"), r.getInt("embedDone"), r.getInt("pending"))
        }
    }

    private fun coverage(): Pair<Int, Int> = db.createStatement().use { st ->
        st.executeQuery(COVERAGE_SQL).use { r -> r.next(); r.getInt("analyzed") to r.getInt("total") }
    }

    private fun setExcluded(bucket: Long, excluded: Boolean) =
        exec(bind(SET_FOLDER_EXCLUDED_SQL, mapOf("bucketId" to bucket, "excluded" to if (excluded) 1 else 0)))

    private fun outputCounts(): List<Int> =
        listOf("analysis", "vector_slot", "ocr_text", "search_fts", "media_features", "similar_group", "similar_member", "album_item")
            .map { t -> db.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM $t").use { it.next(); it.getInt(1) } } }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun ids(sql: String, args: List<Any> = emptyList()): List<Long> = db.prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
        st.executeQuery().use { r -> buildList { while (r.next()) add(r.getLong("id")) } }
    }

    /** Room 의 `:이름` 인자를 값으로 바꾼다(이 시험의 SQL 에는 다른 `:` 가 없다). */
    private fun bind(sql: String, values: Map<String, Any>): String =
        Regex(":(\\w+)").replace(sql) { m -> values.getValue(m.groupValues[1]).toString() }

    /** 내보낸 스키마의 CREATE 문(테이블·색인)과 setupQueries. */
    private fun schemaSql(): List<String> {
        val json = File("schemas/app.potoq.core.database.PotoqDatabase/2.json").readText()
        val token = Regex(""""(tableName|createSql)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        var table = ""
        val out = ArrayList<String>()
        for (m in token.findAll(json)) {
            val v = unescape(m.groupValues[2])
            if (m.groupValues[1] == "tableName") table = v else out += v.replace("\${TABLE_NAME}", table)
        }
        return out
    }

    private fun unescape(s: String): String =
        Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(s) { m ->
            val e = m.groupValues[1]
            when {
                e.length == 5 -> e.substring(1).toInt(16).toChar().toString()
                e == "n" -> "\n"
                e == "t" -> "\t"
                else -> e
            }
        }
}

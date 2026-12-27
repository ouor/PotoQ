package app.potoq.core.database.media

import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.exportedSchemaSql
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaSurface
import app.potoq.core.testing.contract.FilterRuleContract
import app.potoq.core.testing.contract.FilterRuleLibrary
import org.junit.After
import org.junit.Before
import java.sql.Connection
import java.sql.DriverManager

/**
 * 실제 SQL([MediaFilterSql.where] + [AlbumScope.of])도 필터 규칙 계약을 지킨다. 가짜 쪽은 `:core:testing` FakeFilterRuleTest.
 * 내보낸 Room 스키마로 만든 SQLite(JDBC)에 [FilterRuleLibrary] 를 넣는다.
 */
class FilterRuleSqlTest : FilterRuleContract() {
    private lateinit var db: Connection

    private val entities: Map<Long, AlbumEntity> = FilterRuleLibrary.albums.associate { a ->
        a.id to AlbumEntity(
            id = a.id,
            type = when (a.type) {
                AlbumType.USER -> AlbumTypes.USER
                AlbumType.SMART -> AlbumTypes.SMART
                AlbumType.PLACE -> AlbumTypes.PLACE
                AlbumType.CATEGORY -> AlbumTypes.CATEGORY
                else -> error("not stored: ${a.type}")
            },
            name = "a${a.id}", createdAt = 0, updatedAt = 0, isArchived = a.archived,
            queryJson = a.category?.let { CategoryCodes.of(it).toString() } ?: a.query?.encode(),
        )
    }

    @Before fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { st -> exportedSchemaSql().forEach(st::execute) }
        for (p in FilterRuleLibrary.photos) {
            val type = if (p.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE
            exec(
                "INSERT INTO media(id, volume_name, media_type, bucket_id, sort_key, day_key, month_key, source, media_sig) " +
                    "VALUES(${p.id}, 'external_primary', $type, ${p.bucket}, ${1000 + p.id}, 20261226, 202612, ${MediaFilterSql.sourceCode(p.source)}, 's${p.id}')",
            )
            p.category?.let { exec("INSERT INTO media_features(media_id, category) VALUES(${p.id}, ${CategoryCodes.of(it)})") }
            if (p.archived) exec("INSERT INTO media_flag(media_id, is_archived) VALUES(${p.id}, 1)")
        }
        for ((id, c) in FilterRuleLibrary.categoryIncluded) exec("INSERT INTO category_override(media_id, category, included) VALUES($id, ${CategoryCodes.of(c)}, 1)")
        exec("INSERT INTO folder_attr(bucket_id, analysis_excluded) VALUES(${FilterRuleLibrary.EXCLUDED_BUCKET}, 1)")
        exec("INSERT INTO folder_attr(bucket_id, is_archived) VALUES(${FilterRuleLibrary.ARCHIVED_BUCKET}, 1)")
        for (a in FilterRuleLibrary.albums) {
            val e = entities.getValue(a.id)
            exec(
                "INSERT INTO album(id, type, name, created_at, updated_at, is_archived, query_json) " +
                    "VALUES(${e.id}, ${e.type}, '${e.name}', 0, 0, ${if (e.isArchived) 1 else 0}, ${e.queryJson?.let { "'$it'" } ?: "NULL"})",
            )
            // 검색 저장 앨범 물질화(SearchCore 와 같다): 제외 폴더를 숨기지 않은 검색 결과를 자동 항목으로 넣는다.
            val auto = a.query?.let { q -> select(MediaFilterSql.where(q.filter.copy(surface = MediaSurface.LIBRARY), null)) }.orEmpty()
            auto.forEach { exec("INSERT INTO album_item(album_id, media_id, added_at, origin) VALUES(${a.id}, $it, 0, ${AlbumOrigins.AUTO})") }
            (a.members - auto).forEach { exec("INSERT INTO album_item(album_id, media_id, added_at, origin) VALUES(${a.id}, $it, 0, ${AlbumOrigins.USER})") }
        }
    }

    @After fun tearDown() = db.close()

    override fun ids(filter: MediaFilter): Set<Long> {
        val scope = AlbumScope.of(filter.album, (filter.album as? AlbumId.Stored)?.let { entities[it.id] }, recentSinceEpochSec = 0)
        return select(MediaFilterSql.where(filter, scope)).toSet()
    }

    private fun select(w: SqlWhere): List<Long> = db.prepareStatement("SELECT m.id AS id FROM media m WHERE ${w.clause}").use { st ->
        w.args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
        st.executeQuery().use { r -> buildList { while (r.next()) add(r.getLong("id")) } }
    }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }
}

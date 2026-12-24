package app.potoq.core.data.library

import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.MediaRow
import app.potoq.core.database.media.rawQuery
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow

/**
 * 타임라인 위치 계산(ARCHITECTURE 2.9 r2). 그리드 절대 인덱스는 DB 집계(날짜별 개수)가 정한다.
 * 모든 질의가 같은 [MediaFilterSql.where] 를 써서 레이아웃·페이지·indexOf 가 서로 맞는다.
 */
class TimelineQueries(private val dao: MediaDao) {

    /** `GROUP BY day_key` 집계 → [TimelineLayout]. 4만 장·1,500일에서 수십 ms. */
    suspend fun layout(filter: MediaFilter, scope: AlbumScope?): TimelineLayout {
        val w = MediaFilterSql.where(filter, scope)
        val rows = dao.dayCounts(
            rawQuery("SELECT m.day_key AS day_key, COUNT(*) AS count FROM media m WHERE ${w.clause} GROUP BY m.day_key ORDER BY m.day_key DESC", w.args),
        )
        val days = IntArray(rows.size) { rows[it].dayKey }
        val counts = IntArray(rows.size) { rows[it].count }
        return TimelineLayout.of(days, counts)
    }

    /**
     * 절대 인덱스 [start] 부터 [end](제외)까지의 칸. 머리글을 레이아웃 위치에 끼운다.
     * 사진 행은 한 번의 질의로 읽는다: 첫 날 안 오프셋부터 필요한 수만큼(`sort_key` 내림차순이면 `day_key` 도 내림차순).
     * 읽은 수가 레이아웃과 다르면(그 사이 DB 가 바뀜) null — 호출 쪽이 무효화한다.
     */
    suspend fun rows(layout: TimelineLayout, filter: MediaFilter, scope: AlbumScope?, start: Int, end: Int): List<TimelineRow>? {
        if (start >= end) return emptyList()
        val firstDay = layout.dayPositionAt(start)
        val lastDay = layout.dayPositionAt(end - 1)
        // 필요한 사진 수와 첫 날 안 오프셋
        val headerOfFirst = layout.firstIndex[firstDay]
        val offsetInFirst = (start - headerOfFirst - 1).coerceAtLeast(0)
        var needed = 0
        for (d in firstDay..lastDay) {
            val h = layout.firstIndex[d]
            val from = maxOf(start, h + 1)
            val to = minOf(end, h + 1 + layout.counts[d])
            if (to > from) needed += to - from
        }
        val media: List<MediaRow> = if (needed == 0) {
            emptyList()
        } else {
            val w = MediaFilterSql.where(filter, scope)
            dao.rows(
                rawQuery(
                    "SELECT ${MediaFilterSql.ROW_COLUMNS} FROM media m WHERE ${w.clause} AND m.day_key <= ? AND m.day_key >= ?" +
                        " ORDER BY ${MediaFilterSql.ORDER} LIMIT ? OFFSET ?",
                    w.args + listOf(layout.days[firstDay], layout.days[lastDay], needed, offsetInFirst),
                ),
            )
        }
        if (media.size != needed) return null

        val out = ArrayList<TimelineRow>(end - start)
        var m = 0
        for (d in firstDay..lastDay) {
            val h = layout.firstIndex[d]
            if (h in start until end) out += TimelineRow.DayHeader(layout.days[d], layout.counts[d])
            val from = maxOf(start, h + 1)
            val to = minOf(end, h + 1 + layout.counts[d])
            for (i in from until to) {
                val row = media[m++]
                if (row.dayKey != layout.days[d]) return null
                out += TimelineRow.Cell(row.toItem())
            }
        }
        return out
    }

    /** [ref] 의 절대 인덱스: 그 날 머리글 + 1 + 그 날 안에서 앞선 사진 수. */
    suspend fun indexOf(layout: TimelineLayout, filter: MediaFilter, scope: AlbumScope?, ref: MediaRef): Int? {
        val w = MediaFilterSql.where(filter, scope)
        val pos = dao.position(rawQuery("SELECT m.id, m.sort_key, m.day_key FROM media m WHERE ${w.clause} AND m.id = ?", w.args + ref.id))
            ?: return null
        val header = layout.headerIndexOf(pos.dayKey) ?: return null
        val before = dao.countOf(
            rawQuery(
                "SELECT COUNT(*) FROM media m WHERE ${w.clause} AND m.day_key = ? AND (m.sort_key > ? OR (m.sort_key = ? AND m.id > ?))",
                w.args + listOf(pos.dayKey, pos.sortKey, pos.sortKey, pos.id),
            ),
        )
        return header + 1 + before
    }

    suspend fun refsInDay(filter: MediaFilter, scope: AlbumScope?, dayKey: Int): List<MediaRef> {
        val w = MediaFilterSql.where(filter, scope)
        return dao.ids(rawQuery("SELECT m.id, m.media_type FROM media m WHERE ${w.clause} AND m.day_key = ? ORDER BY ${MediaFilterSql.ORDER}", w.args + dayKey))
            .map { it.toRef() }
    }

    suspend fun refs(filter: MediaFilter, scope: AlbumScope?): List<MediaRef> {
        val w = MediaFilterSql.where(filter, scope)
        return dao.ids(rawQuery("SELECT m.id, m.media_type FROM media m WHERE ${w.clause} ORDER BY ${MediaFilterSql.ORDER}", w.args))
            .map { it.toRef() }
    }

    suspend fun page(filter: MediaFilter, scope: AlbumScope?, offset: Int, limit: Int): List<MediaRow> {
        val w = MediaFilterSql.where(filter, scope)
        return dao.rows(rawQuery("SELECT ${MediaFilterSql.ROW_COLUMNS} FROM media m WHERE ${w.clause} ORDER BY ${MediaFilterSql.ORDER} LIMIT ? OFFSET ?", w.args + listOf(limit, offset)))
    }

    suspend fun count(filter: MediaFilter, scope: AlbumScope?): Int {
        val w = MediaFilterSql.where(filter, scope)
        return dao.countOf(rawQuery("SELECT COUNT(*) FROM media m WHERE ${w.clause}", w.args))
    }

    suspend fun positionOf(filter: MediaFilter, scope: AlbumScope?, ref: MediaRef): Int? {
        val w = MediaFilterSql.where(filter, scope)
        val pos = dao.position(rawQuery("SELECT m.id, m.sort_key, m.day_key FROM media m WHERE ${w.clause} AND m.id = ?", w.args + ref.id))
            ?: return null
        return dao.countOf(
            rawQuery(
                "SELECT COUNT(*) FROM media m WHERE ${w.clause} AND (m.sort_key > ? OR (m.sort_key = ? AND m.id > ?))",
                w.args + listOf(pos.sortKey, pos.sortKey, pos.id),
            ),
        )
    }
}

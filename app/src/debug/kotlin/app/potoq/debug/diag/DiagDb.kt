package app.potoq.debug.diag

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.potoq.core.common.diag.UsageEvent
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 디버그 전용 사용 기록 저장소(ADR-0012): 앱 전용 저장소의 `diag.db`(potoq.db 와 분리), 고리 버퍼 [MAX_ROWS]행·[MAX_AGE_MS].
 * 보는 길은 `usage dump|stats`(logcat `Potoq/Diag`)와 `run-as com.ouor.potoq.debug` 뿐.
 * 쓰기는 한 줄짜리 실행기에서 한다(UI 스레드를 막지 않는다).
 */
@Singleton
class DiagDb @Inject constructor(
    @ApplicationContext context: Context,
    private val clock: Clock,
) : UsageLog {
    private val helper = object : SQLiteOpenHelper(context, NAME, null, VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE usage (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, kind TEXT NOT NULL, " +
                    "name TEXT NOT NULL, count INTEGER, ms INTEGER, detail TEXT)",
            )
            db.execSQL("CREATE INDEX usage_ts ON usage(ts)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS usage")
            onCreate(db)
        }
    }
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "potoq-diag").apply { isDaemon = true } }
    private val sinceTrim = AtomicInteger(TRIM_EVERY)

    data class Row(val id: Long, val ts: Long, val kind: String, val name: String, val count: Int?, val ms: Long?, val detail: String?)

    override fun record(event: UsageEvent) {
        val ts = clock.nowMs()
        val values = ContentValues().apply {
            put("ts", ts)
            when (event) {
                is UsageEvent.Screen -> { put("kind", "screen"); put("name", event.name) }
                is UsageEvent.Action -> { put("kind", "action"); put("name", event.name); put("count", event.count); event.ms?.let { put("ms", it) } }
                is UsageEvent.Search -> { put("kind", "search"); put("name", event.kind); put("count", event.results); put("ms", event.ms); put("detail", event.query) }
                is UsageEvent.Timing -> { put("kind", "timing"); put("name", event.name); put("ms", event.ms) }
                is UsageEvent.Error -> { put("kind", "error"); put("name", "${event.area}/${event.kind}"); event.cause?.let { put("detail", it) } }
            }
        }
        writer.execute {
            runCatching {
                val db = helper.writableDatabase
                db.insert("usage", null, values)
                if (sinceTrim.incrementAndGet() >= TRIM_EVERY) {
                    sinceTrim.set(0)
                    trim(db, ts)
                }
            }.onFailure { PotoqLog.w(TAG, it) { "usage write failed" } }
        }
    }

    /** 최근 [limit]행(오래된 것부터). */
    fun recent(limit: Int): List<Row> = onWriter {
        helper.readableDatabase.rawQuery(
            "SELECT id, ts, kind, name, count, ms, detail FROM (SELECT * FROM usage ORDER BY id DESC LIMIT ?) ORDER BY id",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Row(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), if (c.isNull(4)) null else c.getInt(4), if (c.isNull(5)) null else c.getLong(5), c.getString(6)))
                }
            }
        }
    }

    data class Stat(val kind: String, val name: String, val n: Int, val medianMs: Long?, val maxMs: Long?)

    /** 종류·이름별 횟수와 걸린 시간 중앙값·최댓값. */
    fun stats(): Pair<Int, List<Stat>> = onWriter {
        val db = helper.readableDatabase
        val total = db.rawQuery("SELECT COUNT(*) FROM usage", null).use { it.moveToFirst(); it.getInt(0) }
        val groups = mutableMapOf<Pair<String, String>, MutableList<Long?>>()
        db.rawQuery("SELECT kind, name, ms FROM usage", null).use { c ->
            while (c.moveToNext()) groups.getOrPut(c.getString(0) to c.getString(1)) { mutableListOf() } += if (c.isNull(2)) null else c.getLong(2)
        }
        total to groups.map { (k, v) ->
            val ms = v.filterNotNull().sorted()
            Stat(k.first, k.second, v.size, ms.getOrNull(ms.size / 2), ms.lastOrNull())
        }.sortedWith(compareBy({ it.kind }, { -it.n }))
    }

    fun clear(): Int = onWriter { helper.writableDatabase.delete("usage", null, null) }

    fun count(): Int = onWriter { helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM usage", null).use { it.moveToFirst(); it.getInt(0) } }

    private fun trim(db: SQLiteDatabase, now: Long) {
        db.execSQL("DELETE FROM usage WHERE ts < ? OR id <= (SELECT MAX(id) FROM usage) - ?", arrayOf<Any>(now - MAX_AGE_MS, MAX_ROWS))
    }

    /** 읽기도 쓰기 실행기에서: 앞서 넣은 기록이 다 들어간 뒤에 읽는다. */
    private fun <T> onWriter(block: () -> T): T = writer.submit(block).get()

    companion object {
        const val NAME = "diag.db"
        private const val VERSION = 1
        const val MAX_ROWS = 20_000
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val TRIM_EVERY = 200
        private const val TAG = "Diag"
    }
}

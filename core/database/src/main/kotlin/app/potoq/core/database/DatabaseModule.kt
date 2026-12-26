package app.potoq.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.potoq.core.common.di.Dispatcher
import app.potoq.core.common.di.PotoqDispatcher
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.Category
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher

object PotoqDatabases {
    /**
     * 실제 DB. WAL + 번들 SQLite(기기 SQLite 버전 차이 제거).
     * v1 = 첫 공개(0.8.x), 그 뒤로는 [PotoqMigrations] 로 올린다(v2 = 0.9.0). 마이그레이션 경로가 없는 개발 설치본만
     * **디버그 빌드(앱이 debuggable)에서** 지우고 새로 만든다. 릴리스에는 파괴적 대체가 없다.
     */
    fun build(context: Context, io: CoroutineDispatcher, name: String? = PotoqDatabase.NAME): PotoqDatabase {
        val builder = if (name == null) {
            Room.inMemoryDatabaseBuilder(context, PotoqDatabase::class.java)
        } else {
            Room.databaseBuilder(context, PotoqDatabase::class.java, name)
        }
        val log = LogCallback(name ?: ":memory:", System.nanoTime())
        return builder
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(io)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(*PotoqMigrations.ALL)
            .addCallback(SeedCallback)
            .addCallback(log)
            .apply { if (isDebuggable(context)) fallbackToDestructiveMigration(dropAllTables = true) }
            .build()
    }

    /**
     * `Potoq/Db` 로그(ARCHITECTURE 13.4): 만들기·열기(빌드부터 첫 열림까지 시간, 스키마 버전), 디버그 파괴적 대체(w).
     * 마이그레이션이 생기면 각 Migration 이 전후 버전과 시간을 같은 태그로 남긴다(첫 공개 전에는 v1 하나).
     */
    private class LogCallback(private val name: String, private val builtAtNs: Long) : RoomDatabase.Callback() {
        override fun onCreate(connection: SQLiteConnection) {
            PotoqLog.i(TAG) { "create $name v${PotoqDatabase.VERSION}" }
        }

        override fun onDestructiveMigration(connection: SQLiteConnection) {
            PotoqLog.w(TAG) { "destructive migration $name -> v${PotoqDatabase.VERSION} (debug only: schema changed before first release; all tables dropped)" }
        }

        override fun onOpen(connection: SQLiteConnection) {
            PotoqLog.i(TAG) { "open $name v${userVersion(connection)} ${(System.nanoTime() - builtAtNs) / 1_000_000}ms after build" }
        }

        private fun userVersion(connection: SQLiteConnection): Int =
            connection.prepare("PRAGMA user_version").use { if (it.step()) it.getLong(0).toInt() else -1 }
    }

    private const val TAG = "Db"

    /** 앱 빌드 종류로 판단(라이브러리 BuildConfig 는 앱의 빌드 종류와 다를 수 있다). */
    private fun isDebuggable(context: Context): Boolean =
        context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** 분류 앨범 5개(A-03). 영수증·서류는 기본 보호(A-09). query_json = 분류 코드. */
    internal object SeedCallback : RoomDatabase.Callback() {
        override fun onCreate(connection: SQLiteConnection) {
            val now = System.currentTimeMillis()
            Category.entries.forEachIndexed { i, c ->
                val protected = if (c == Category.RECEIPT_DOCUMENT) 1 else 0
                connection.execSQL(
                    "INSERT INTO album(type, name, created_at, updated_at, is_protected, is_archived, query_json, sort_order) " +
                        "VALUES (${AlbumTypes.CATEGORY}, '${c.name}', $now, $now, $protected, 0, '${CategoryCodes.of(c)}', $i)",
                )
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context, @Dispatcher(PotoqDispatcher.IO) io: CoroutineDispatcher): PotoqDatabase =
        PotoqDatabases.build(context, io)

    @Provides fun mediaDao(db: PotoqDatabase) = db.mediaDao()
    @Provides fun albumDao(db: PotoqDatabase) = db.albumDao()
    @Provides fun mediaFlagDao(db: PotoqDatabase) = db.mediaFlagDao()
    @Provides fun basketDao(db: PotoqDatabase) = db.basketDao()
    @Provides fun sentRecordDao(db: PotoqDatabase) = db.sentRecordDao()
    @Provides fun relinkDao(db: PotoqDatabase) = db.relinkDao()
    @Provides fun indexDao(db: PotoqDatabase) = db.indexDao()
    @Provides fun indexQueryDao(db: PotoqDatabase) = db.indexQueryDao()
    @Provides fun searchHistoryDao(db: PotoqDatabase) = db.searchHistoryDao()
    @Provides fun pickProgressDao(db: PotoqDatabase) = db.pickProgressDao()
    @Provides fun placeDao(db: PotoqDatabase) = db.placeDao()
    @Provides fun analysisDao(db: PotoqDatabase) = db.analysisDao()
}

package app.potoq.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.potoq.core.common.di.Dispatcher
import app.potoq.core.common.di.PotoqDispatcher
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.Category
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

object PotoqDatabases {
    /**
     * 실제 DB. WAL + 번들 SQLite(기기 SQLite 버전 차이 제거).
     * 첫 공개 배포 전까지 스키마는 v1 에 머문다(DATABASE.md). 그동안 스키마가 바뀌면 개발 설치본은 identity hash 가 달라
     * 열리지 않으므로, **디버그 빌드(앱이 debuggable)에서만** 지우고 새로 만든다. 릴리스에는 파괴적 대체가 없다.
     */
    fun build(context: Context, io: CoroutineDispatcher, name: String? = PotoqDatabase.NAME): PotoqDatabase {
        val builder = if (name == null) {
            Room.inMemoryDatabaseBuilder(context, PotoqDatabase::class.java)
        } else {
            Room.databaseBuilder(context, PotoqDatabase::class.java, name)
        }
        return builder
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(io)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(SeedCallback)
            .apply { if (isDebuggable(context)) fallbackToDestructiveMigration(dropAllTables = true) }
            .build()
    }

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

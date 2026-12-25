package app.potoq.core.download.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/**
 * `download.db`(ARCHITECTURE 4.2, 코어 C 소유). 다운로드 진행과 네트워크 사용 기록만 둔다.
 * 둘 다 다시 만들 수 있는 데이터라 사용자 데이터 규칙(파괴적 마이그레이션 금지)의 대상은 아니지만,
 * 네트워크 기록은 사용자에게 보이므로 마이그레이션으로 보존한다.
 */
@Database(entities = [DownloadFileEntity::class, NetworkLogEntity::class], version = 3, exportSchema = true)
internal abstract class DownloadDatabase : RoomDatabase() {
    abstract fun files(): DownloadFileDao
    abstract fun networkLog(): NetworkLogDao

    companion object {
        const val NAME = "download.db"

        fun build(context: Context, name: String? = NAME): DownloadDatabase {
            val builder = if (name == null) {
                Room.inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
            } else {
                Room.databaseBuilder(context, DownloadDatabase::class.java, name)
            }
            return builder
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(*MIGRATIONS)
                .build()
        }

        /** 파괴적 대체 없음(어느 빌드에서도). 버전을 올릴 때마다 여기에 더하고 DownloadMigrationTest 에 시험을 더한다. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}

/** v2: 보낸 요청 헤더(S2-44). 예전 줄은 빈 값(헤더 기록 없음). */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE network_log ADD COLUMN request_headers TEXT NOT NULL DEFAULT ''")
    }
}

/** v3: 전체 주소와 요청 줄(2B-20). 예전 줄은 빈 값(주소는 호스트·경로로 만들고, 요청 줄은 모름). */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE network_log ADD COLUMN url TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE network_log ADD COLUMN request_line TEXT NOT NULL DEFAULT ''")
    }
}

/** `request_headers` 칸 형식: 한 줄에 `이름: 값`, 줄바꿈으로 구분. HTTP 헤더에는 줄바꿈이 들어갈 수 없다. */
internal object SentHeaderCodec {
    fun encode(headers: List<Pair<String, String>>): String = headers.joinToString("\n") { (n, v) -> "$n: $v" }

    fun decode(text: String): List<Pair<String, String>> =
        if (text.isEmpty()) emptyList()
        else text.split('\n').map { line ->
            val i = line.indexOf(": ")
            if (i < 0) line to "" else line.substring(0, i) to line.substring(i + 2)
        }
}

/**
 * 파일별 받기 진행. [state] 는 [FileState] 값.
 * 해시 중간 상태는 저장하지 않는다(r4 `sha_state` 삭제): 이어받기 후 `.part` 전체를 다시 읽어 계산한다.
 */
@Entity(tableName = "download_file")
internal data class DownloadFileEntity(
    @PrimaryKey val path: String,
    @ColumnInfo(name = "bundle_id") val bundleId: String,
    @ColumnInfo(name = "bytes_done") val bytesDone: Long,
    val etag: String?,
    val state: Int,
)

internal object FileState {
    const val PENDING = 0

    /** 압축 파일 크기·해시 확인 끝. */
    const val DOWNLOADED = 1

    /** 풀어서 원본 해시 확인 끝(설치 대기 폴더에 있음). */
    const val EXTRACTED = 2
}

@Entity(tableName = "network_log")
internal data class NetworkLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val purpose: String,
    val host: String,
    val path: String,
    @ColumnInfo(name = "bytes_received") val bytesReceived: Long,
    @ColumnInfo(name = "bytes_sent") val bytesSent: Long,
    @ColumnInfo(name = "http_status") val httpStatus: Int?,
    val result: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    /** [SentHeaderCodec] 형식. */
    @ColumnInfo(name = "request_headers", defaultValue = "''") val requestHeaders: String = "",
    /** `https://호스트/경로`, 쿼리는 가림. v3 전 줄은 빈 값. */
    @ColumnInfo(defaultValue = "''") val url: String = "",
    /** 보낸 요청 줄(`GET /경로 HTTP/1.1`). 보내기 전에 끊겼거나 v3 전 줄이면 빈 값. */
    @ColumnInfo(name = "request_line", defaultValue = "''") val requestLine: String = "",
)

@Dao
internal interface DownloadFileDao {
    @Query("SELECT * FROM download_file WHERE bundle_id = :bundleId")
    suspend fun forBundle(bundleId: String): List<DownloadFileEntity>

    @Query("SELECT * FROM download_file WHERE path = :path AND bundle_id = :bundleId")
    suspend fun get(bundleId: String, path: String): DownloadFileEntity?

    @Upsert
    suspend fun upsert(entity: DownloadFileEntity)

    @Query("DELETE FROM download_file")
    suspend fun clear()
}

@Dao
internal interface NetworkLogDao {
    @Insert
    suspend fun insert(entity: NetworkLogEntity): Long

    @Query("SELECT * FROM network_log ORDER BY ts DESC, id DESC")
    fun observe(): Flow<List<NetworkLogEntity>>

    @Query("SELECT COALESCE(SUM(bytes_sent), 0) FROM network_log")
    fun observeBytesSent(): Flow<Long>
}

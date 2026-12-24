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
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/**
 * `download.db`(ARCHITECTURE 4.2, 코어 C 소유). 다운로드 진행과 네트워크 사용 기록만 둔다.
 * 둘 다 다시 만들 수 있는 데이터라 사용자 데이터 규칙(파괴적 마이그레이션 금지)의 대상은 아니지만,
 * 네트워크 기록은 사용자에게 보이므로 마이그레이션으로 보존한다.
 */
@Database(entities = [DownloadFileEntity::class, NetworkLogEntity::class], version = 1, exportSchema = true)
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
                .build()
        }
    }
}

/**
 * 파일별 받기 진행. [state] 는 [FileState] 값. [shaState] 는 스키마(4.2) 호환용 예비 칸으로 비워 둔다:
 * 해시는 이어받기 후 `.part` 전체를 다시 읽어 계산한다(파일당 수백 MB, S23U 에서 1초 안팎).
 */
@Entity(tableName = "download_file")
internal data class DownloadFileEntity(
    @PrimaryKey val path: String,
    @ColumnInfo(name = "bundle_id") val bundleId: String,
    @ColumnInfo(name = "bytes_done") val bytesDone: Long,
    val etag: String?,
    val state: Int,
    @ColumnInfo(name = "sha_state") val shaState: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is DownloadFileEntity && path == other.path && bundleId == other.bundleId &&
            bytesDone == other.bytesDone && etag == other.etag && state == other.state

    override fun hashCode(): Int = path.hashCode()
}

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

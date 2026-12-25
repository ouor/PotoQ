package app.potoq.core.download.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * download.db 마이그레이션(파괴적 대체 없음). 버전을 올릴 때마다 시험을 하나 더한다.
 * 시험마다 같은 파일 이름을 쓰므로 앞뒤로 지운다(남아 있으면 다음 시험의 createDatabase 가 옛 버전 파일을 만난다).
 */
@RunWith(AndroidJUnit4::class)
class DownloadMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath(TEST_DB),
        driver = BundledSQLiteDriver(),
        databaseClass = DownloadDatabase::class,
    )

    @Before
    fun clearBefore() = deleteTestDb()

    @After
    fun clearAfter() = deleteTestDb()

    private fun deleteTestDb() {
        val file = instrumentation.targetContext.getDatabasePath(TEST_DB)
        listOf("", "-wal", "-shm", "-journal").forEach { java.io.File(file.path + it).delete() }
    }

    /** v1 네트워크 기록은 남고, 보낸 헤더는 빈 값(기록 없음)이 된다. */
    @Test
    fun migrate1To2KeepsNetworkLog() {
        helper.createDatabase(1).apply {
            execSQL(
                "INSERT INTO network_log (id, ts, purpose, host, path, bytes_received, bytes_sent, http_status, result, duration_ms) " +
                    "VALUES (7, 1000, 'MODEL_DOWNLOAD', 'github.com', '/a.gz', 10, 412, 302, 'COMPLETED', 150)",
            )
            close()
        }
        helper.runMigrationsAndValidate(2, DownloadDatabase.MIGRATIONS.toList()).apply {
            prepare("SELECT host, bytes_sent, request_headers FROM network_log WHERE id = 7").use { st ->
                assertThat(st.step()).isTrue()
                assertThat(st.getText(0)).isEqualTo("github.com")
                assertThat(st.getLong(1)).isEqualTo(412L)
                assertThat(st.getText(2)).isEmpty()
            }
            close()
        }
    }

    /** v2 기록은 남고, 주소·요청 줄은 빈 값이 된다(읽을 때 주소는 호스트·경로로 만든다). */
    @Test
    fun migrate2To3KeepsNetworkLog() {
        helper.createDatabase(2).apply {
            execSQL(
                "INSERT INTO network_log (id, ts, purpose, host, path, bytes_received, bytes_sent, http_status, result, duration_ms, request_headers) " +
                    "VALUES (8, 1000, 'MODEL_DOWNLOAD', 'github.com', '/a.gz', 10, 412, 302, 'COMPLETED', 150, 'Host: github.com')",
            )
            close()
        }
        helper.runMigrationsAndValidate(3, DownloadDatabase.MIGRATIONS.toList()).apply {
            prepare("SELECT bytes_sent, request_headers, url, request_line FROM network_log WHERE id = 8").use { st ->
                assertThat(st.step()).isTrue()
                assertThat(st.getLong(0)).isEqualTo(412L)
                assertThat(st.getText(1)).isEqualTo("Host: github.com")
                assertThat(st.getText(2)).isEmpty()
                assertThat(st.getText(3)).isEmpty()
            }
            close()
        }
    }

    private companion object {
        const val TEST_DB = "download-migration-test.db"
    }
}

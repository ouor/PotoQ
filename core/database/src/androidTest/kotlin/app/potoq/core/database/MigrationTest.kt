package app.potoq.core.database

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
 * potoq.db 마이그레이션(ARCHITECTURE 4.1, docs/dev/core-b/DATABASE.md). 버전을 올릴 때마다 시험을 하나 더한다.
 * 시험마다 같은 파일 이름을 쓰므로 앞뒤로 지운다(DownloadMigrationTest 와 같은 방식).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath(TEST_DB),
        driver = BundledSQLiteDriver(),
        databaseClass = PotoqDatabase::class,
    )

    @Before
    fun clearBefore() = deleteTestDb()

    @After
    fun clearAfter() = deleteTestDb()

    private fun deleteTestDb() {
        val file = instrumentation.targetContext.getDatabasePath(TEST_DB)
        listOf("", "-wal", "-shm", "-journal").forEach { java.io.File(file.path + it).delete() }
    }

    /** v1 폴더 보호·보관은 남고, 모든 폴더가 분석 대상(analysis_excluded = 0)이 된다. */
    @Test
    fun migrate1To2KeepsFolderAttrs() {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO folder_attr (bucket_id, is_protected, is_archived) VALUES (42, 1, 0)")
            execSQL("INSERT INTO folder_attr (bucket_id, is_protected, is_archived) VALUES (43, 0, 1)")
            close()
        }
        helper.runMigrationsAndValidate(2, PotoqMigrations.ALL.toList()).apply {
            prepare("SELECT bucket_id, is_protected, is_archived, analysis_excluded FROM folder_attr ORDER BY bucket_id").use { st ->
                assertThat(st.step()).isTrue()
                assertThat(st.getLong(0)).isEqualTo(42L)
                assertThat(st.getLong(1)).isEqualTo(1L)
                assertThat(st.getLong(3)).isEqualTo(0L)
                assertThat(st.step()).isTrue()
                assertThat(st.getLong(0)).isEqualTo(43L)
                assertThat(st.getLong(2)).isEqualTo(1L)
                assertThat(st.getLong(3)).isEqualTo(0L)
            }
            close()
        }
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}

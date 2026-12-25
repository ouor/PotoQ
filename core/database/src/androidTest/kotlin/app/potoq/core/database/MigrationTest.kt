package app.potoq.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 마이그레이션 시험 뼈대(ARCHITECTURE 4.1, docs/dev/core-b/DATABASE.md).
 *
 * 지금(v1, 첫 공개 전): 내보낸 `schemas/.../1.json` 과 현재 엔티티가 같은지만 본다. 스키마를 바꾸고 json 을 다시
 * 내보내지 않으면 여기서 실패한다.
 * 첫 공개 뒤: 스키마를 바꿀 때마다 버전을 올리고 `MIGRATIONS` 에 Migration 을 더한 뒤, 아래처럼 버전별 시험을 하나씩 늘린다.
 *   @Test fun migrate1To2() { helper.createDatabase(1).use { /* v1 행 넣기 */ }; helper.runMigrationsAndValidate(2, MIGRATIONS).use { /* 행 확인 */ } }
 * 그 시점에 DatabaseModule 의 디버그 파괴적 대체(fallbackToDestructiveMigration)를 끈다.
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

    @Test
    fun exportedV1MatchesCurrentSchema() {
        helper.createDatabase(1).close()
        helper.runMigrationsAndValidate(1, MIGRATIONS).close()
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        val MIGRATIONS = emptyList<androidx.room.migration.Migration>()
    }
}

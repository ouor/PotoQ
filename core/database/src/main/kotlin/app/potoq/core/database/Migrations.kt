package app.potoq.core.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * potoq.db 마이그레이션(0.8.x 공개 뒤). 사용자 데이터는 파괴적으로 바꾸지 않는다.
 * 버전을 올릴 때마다 여기에 더하고 MigrationTest 에 시험을 하나 더한다.
 */
object PotoqMigrations {
    /** v2: 분석할 폴더(0.9.0). 예전 폴더는 모두 분석 대상(0). */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE folder_attr ADD COLUMN analysis_excluded INTEGER NOT NULL DEFAULT 0")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}

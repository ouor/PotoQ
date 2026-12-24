package app.potoq.core.database

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection

/**
 * 쓰기 트랜잭션. 드라이버(BundledSQLiteDriver) 모드에서는 `withTransaction` 을 쓸 수 없다(SupportSQLite 없음).
 * 안에서 부르는 DAO 함수는 같은 연결·같은 트랜잭션에 들어간다.
 */
suspend fun <R> PotoqDatabase.write(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }

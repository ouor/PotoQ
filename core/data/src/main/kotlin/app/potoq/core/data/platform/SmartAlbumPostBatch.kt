package app.potoq.core.data.platform

import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.data.search.SmartAlbumRefresher
import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 분석 배치 뒤 검색 저장 앨범 다시 채우기(코어 A [SmartAlbumRefresher], 부르는 쪽은 코어 C).
 * 배치는 수 초마다 끝나므로 최대 [MIN_INTERVAL_MS] 에 한 번만 돈다(새 결과가 앨범에 늦어도 1분 안에 들어간다).
 */
@Singleton
internal class SmartAlbumPostBatch @Inject constructor(private val refresher: SmartAlbumRefresher) : PostBatchStage {
    override val name: String = "smart-albums"
    private var lastRun = 0L

    override suspend fun afterBatch(changedDayKeys: Set<Int>) {
        val now = SystemClock.elapsedRealtime()
        if (lastRun != 0L && now - lastRun < MIN_INTERVAL_MS) return
        lastRun = now
        val n = refresher.refreshAll()
        if (n > 0) PotoqLog.i("Analysis") { "smart albums refreshed: $n" }
    }

    private companion object {
        const val MIN_INTERVAL_MS = 60_000L
    }
}

package app.potoq.core.data.album

import android.os.SystemClock
import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.common.log.PotoqLog
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 분석 배치 뒤 장소 앨범 다시 채우기(A-06 "이후 그 장소 사진이 자동 추가"). 위치는 분석 단계가 채우므로 배치 뒤가 맞는 때.
 * 배치는 수 초마다 끝나므로 1분에 한 번만.
 */
@Singleton
class PlaceAlbumPostBatch @Inject constructor(private val writer: AutoAlbumWriter) : PostBatchStage {
    override val name: String = "place-albums"
    private var lastRun = 0L

    override suspend fun afterBatch(changedDayKeys: Set<Int>) {
        val now = SystemClock.elapsedRealtime()
        if (lastRun != 0L && now - lastRun < MIN_INTERVAL_MS) return
        lastRun = now
        val n = writer.materializePlaces()
        if (n > 0) PotoqLog.i("Analysis") { "place albums: +$n" }
    }

    private companion object {
        const val MIN_INTERVAL_MS = 60_000L
    }
}

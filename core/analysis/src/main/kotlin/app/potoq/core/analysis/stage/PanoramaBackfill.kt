package app.potoq.core.analysis.stage

import android.content.Context
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.analysis.AnalysisDao
import app.potoq.core.database.index.IndexDao
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 조각 벡터(S2-60) 전에 임베딩된 넓은 파노라마만 다시 임베딩 대상으로 돌린다(아키텍처 리뷰 cycle2 m3).
 *
 * EMBED 단계 버전은 올리지 않는다. 올리면 그 버전을 섞는 품질·글자·분류까지 모든 사진이 다시 돌고 분석 범위가 0이 된다.
 * 대신 "파노라마인데 벡터가 하나뿐인" 사진의 장부 embed 버전만 0으로 둔다. 다른 단계 버전은 그대로라 EMBED 만 다시 돈다.
 * 분석 범위는 그 사진 수만큼만 잠깐 줄어든다. 첫 벡터(사진 전체)는 같은 방식으로 다시 만들어지므로 하위 단계 결과는 유효하다.
 *
 * 묶음(embed 버전)마다 한 번만 한다(표시 파일). 조각을 못 만든 사진이 매 배치 다시 뽑히는 일을 막는다.
 * 새 묶음이 깔리면 EMBED 버전이 바뀌어 어차피 전부 다시 임베딩되고, 그때 표시도 새 버전으로 바뀐다.
 */
@Singleton
class PanoramaBackfill internal constructor(
    private val marker: File,
    private val find: suspend (embedVersion: Int) -> List<Long>,
    private val invalidate: suspend (ids: List<Long>) -> Unit,
) {
    @Inject constructor(@ApplicationContext context: Context, index: IndexDao, analysis: AnalysisDao) : this(
        File(context.noBackupFilesDir, "index/panorama-backfill"),
        { v -> index.panoramasWithoutTiles(v, PanoramaTiles.MIN_ASPECT) },
        { ids ->
            val now = System.currentTimeMillis()
            analysis.inTransaction { ids.forEach { setEmbed(it, 0, null, now) } }
        },
    )

    @Volatile private var doneFor = 0

    /** 되돌린 사진 수(이미 했으면 0). [embedVersion] = 지금 EMBED 단계 버전. */
    suspend fun runOnce(embedVersion: Int): Int {
        if (embedVersion <= 0 || doneFor == embedVersion) return 0
        if (marker.readTextOrNull()?.trim()?.toIntOrNull() == embedVersion) {
            doneFor = embedVersion
            return 0
        }
        val ids = find(embedVersion)
        ids.chunked(CHUNK).forEach { invalidate(it) }
        marker.parentFile?.mkdirs()
        marker.writeText(embedVersion.toString())
        doneFor = embedVersion
        PotoqLog.i(TAG) { "panorama backfill: ${ids.size} photos back to embed" }
        return ids.size
    }

    private fun File.readTextOrNull(): String? = if (isFile) runCatching { readText() }.getOrNull() else null

    private companion object {
        const val TAG = "Analysis"
        const val CHUNK = 450
    }
}

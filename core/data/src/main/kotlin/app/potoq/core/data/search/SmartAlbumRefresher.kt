package app.potoq.core.data.search

import app.potoq.core.data.album.AutoAlbumWriter
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.SearchQuery
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 검색 저장 앨범(S-09) 다시 채우기: 저장된 질의를 지금 시각(상대 기간 포함)으로 다시 풀어 [AutoAlbumWriter] 에 넘긴다.
 * 부르는 곳: 분석 배치 뒤, 날짜·시간대가 바뀐 뒤 첫 실행(코어 C/앱이 연결).
 */
@Singleton
class SmartAlbumRefresher @Inject constructor(
    private val albums: AlbumDao,
    private val core: SearchCore,
    private val writer: AutoAlbumWriter,
) {
    suspend fun refreshAll(): Int = withContext(Dispatchers.IO) {
        var n = 0
        for (a in albums.byType(AlbumTypes.SMART)) {
            val q = a.queryJson?.let { runCatching { SearchQuery.decode(it) }.getOrNull() } ?: continue
            writer.materialize(a.id, core.matchingIds(q))
            n++
        }
        n
    }
}

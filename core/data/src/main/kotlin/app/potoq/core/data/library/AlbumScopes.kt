package app.potoq.core.data.library

import app.potoq.core.common.time.Clock
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.model.AlbumId
import javax.inject.Inject

/** [AlbumId] → SQL 범위([AlbumScope.of]). 저장된 앨범은 종류를 DB 에서 확인한다(분류 앨범 = 조건, 나머지 = 물질화 항목). */
class AlbumScopes @Inject constructor(private val albums: AlbumDao, private val clock: Clock) {
    suspend fun of(id: AlbumId?): AlbumScope? =
        AlbumScope.of(id, (id as? AlbumId.Stored)?.let { albums.byId(it.id) }, clock.nowMs() / 1000 - RECENT_DAYS * 86_400)

    private companion object {
        const val RECENT_DAYS = 30L
    }
}

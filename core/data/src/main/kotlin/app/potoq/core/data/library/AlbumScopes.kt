package app.potoq.core.data.library

import app.potoq.core.common.time.Clock
import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.media.AlbumScope
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.model.AlbumId
import app.potoq.core.model.BasicAlbum
import javax.inject.Inject

/** [AlbumId] → SQL 범위. 저장된 앨범은 종류를 DB 에서 확인한다(분류 앨범 = 조건, 나머지 = 물질화 항목). */
class AlbumScopes @Inject constructor(private val albums: AlbumDao, private val clock: Clock) {
    suspend fun of(id: AlbumId?): AlbumScope? = when (id) {
        null -> null
        is AlbumId.Folder -> AlbumScope.Folder(id.bucketId)
        is AlbumId.Basic -> when (id.kind) {
            BasicAlbum.FAVORITES -> AlbumScope.Favorites
            BasicAlbum.VIDEOS -> AlbumScope.Videos
            BasicAlbum.RECENT -> AlbumScope.RecentlyAdded(clock.nowMs() / 1000 - RECENT_DAYS * 86_400)
            BasicAlbum.ARCHIVE -> AlbumScope.Archive
        }
        is AlbumId.Stored -> {
            val album = albums.byId(id.id)
            when {
                album == null -> AlbumScope.Nothing
                album.type == AlbumTypes.CATEGORY ->
                    album.queryJson?.toIntOrNull()?.let(CategoryCodes::toCategory)?.let { AlbumScope.OfCategory(it) } ?: AlbumScope.Nothing
                // 검색 저장 앨범: 자동 항목 중 분석 제외 폴더 사진은 숨긴다(0.9.2).
                album.type == AlbumTypes.SMART -> AlbumScope.Items(album.id, hideExcludedAuto = true)
                else -> AlbumScope.Items(album.id)
            }
        }
    }

    private companion object {
        const val RECENT_DAYS = 30L
    }
}

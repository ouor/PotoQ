package app.potoq.core.data.debug

import android.content.Context
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.rawQuery
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.sync.MediaSyncer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.Instant
import javax.inject.Inject

/**
 * `state` 의 라이브러리·DB 단락(ARCHITECTURE 13.3, 디버그 전용): 권한, 미러 행 수, 볼륨별 sync_state, 마지막 동기화,
 * 사용자 데이터 행 수, DB 파일 크기. 숫자와 id 만(경로·이름 없음).
 */
class LibraryDiagState @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MediaDao,
    private val access: MediaAccess,
    private val syncer: MediaSyncer,
) : DiagStateSection {
    override val title = "library"

    override suspend fun lines(): List<String> {
        val out = ArrayList<String>()
        access.refresh()
        out += "access=${access.levelFlow.value} manageMedia=${access.manageMediaFlow.value} location=${access.locationFlow.value}"
        out += "media visible=${dao.count()} trashed=${dao.trashedCount()} hiddenVolume=${count("SELECT COUNT(*) FROM media WHERE volume_present = 0")}" +
            " total=${count("SELECT COUNT(*) FROM media")} motionUnchecked=${count("SELECT COUNT(*) FROM media WHERE motion_kind IS NULL AND media_type = 1")}" +
            " withLocation=${count("SELECT COUNT(*) FROM media WHERE lat_e7 IS NOT NULL")}"
        for (s in dao.syncStates()) {
            out += "sync_state ${s.volumeName} version=${s.version} generation=${s.generation} zone=${s.zoneId} at=${Instant.ofEpochMilli(s.syncedAt)}"
        }
        out += "sync phase=${syncer.phase.value} last=${syncer.lastStats.value ?: "-"}"
        out += "user albums=${count("SELECT COUNT(*) FROM album")} albumItems=${count("SELECT COUNT(*) FROM album_item")}" +
            " flags=${count("SELECT COUNT(*) FROM media_flag")} folderAttrs=${count("SELECT COUNT(*) FROM folder_attr")}" +
            " sent=${count("SELECT COUNT(*) FROM sent_record")} basket=${count("SELECT COUNT(*) FROM basket_item")}" +
            " placeClusters=${count("SELECT COUNT(*) FROM place_cluster")}"
        val file = context.getDatabasePath(PotoqDatabase.NAME)
        val wal = context.getDatabasePath("${PotoqDatabase.NAME}-wal")
        out += "db v${PotoqDatabase.VERSION} size=${file.length() / 1024}KB wal=${wal.length() / 1024}KB"
        return out
    }

    private suspend fun count(sql: String): Int = runCatching { dao.countOf(rawQuery(sql, emptyList())) }.getOrDefault(-1)
}

@Module
@InstallIn(SingletonComponent::class)
interface DataDiagModule {
    @Binds @IntoSet fun library(impl: LibraryDiagState): DiagStateSection
}

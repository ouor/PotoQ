package app.potoq.core.data.system

import android.content.Context
import android.os.StatFs
import app.potoq.core.domain.StorageRepository
import app.potoq.core.model.StorageUsage
import app.potoq.core.media.thumb.MediaThumbnails
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 저장 공간(X-07, ARCHITECTURE 4.3 디렉터리 기준).
 * - 분석 데이터: `databases/potoq.db*` + `noBackupFilesDir/index/`
 * - 모델: `noBackupFilesDir/models/` + `ctx-cache/`(모델에서 만든 컴파일 캐시)
 * - 준비 캐시: `cacheDir/share/` + `cacheDir/pdf/`
 * - 썸네일 캐시: 디스크 캐시를 끄므로 항상 0(r4). 설정 화면은 0인 줄을 그리지 않는다.
 */
@Singleton
class RealStorageRepository @Inject constructor(@ApplicationContext private val context: Context) : StorageRepository {
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun usage(): Flow<StorageUsage> = changed.onStart { emit(Unit) }.map { measure() }.flowOn(Dispatchers.IO)

    private fun measure(): StorageUsage {
        val dbDir = context.getDatabasePath("potoq.db").parentFile
        val db = dbDir?.listFiles { f -> f.name.startsWith("potoq.db") }.orEmpty().sumOf { it.length() }
        val noBackup = context.noBackupFilesDir
        val stat = StatFs(context.filesDir.path)
        return StorageUsage(
            analysisDataBytes = db + sizeOf(File(noBackup, "index")),
            thumbnailCacheBytes = 0,
            modelBytes = sizeOf(File(noBackup, "models")) + sizeOf(File(noBackup, "ctx-cache")),
            preparedCacheBytes = sizeOf(File(context.cacheDir, "share")) + sizeOf(File(context.cacheDir, "pdf")),
            deviceFreeBytes = stat.availableBytes,
            deviceTotalBytes = stat.totalBytes,
        )
    }

    private fun sizeOf(f: File): Long = if (!f.exists()) 0 else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** 디스크 캐시가 없으므로 메모리 캐시만 비운다. 비운 디스크 바이트 = 0. */
    override suspend fun clearThumbnailCache(): Long {
        withContext(Dispatchers.Main) { MediaThumbnails.clearMemoryCaches() }
        changed.tryEmit(Unit)
        return 0
    }
}

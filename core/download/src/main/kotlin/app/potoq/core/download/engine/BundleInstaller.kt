package app.potoq.core.download.engine

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.BundleSpec
import app.potoq.core.download.Compression
import app.potoq.core.download.InstallFailure
import app.potoq.core.download.ModelFile
import app.potoq.core.download.db.DownloadFileDao
import app.potoq.core.download.db.DownloadFileEntity
import app.potoq.core.download.db.FileState
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

internal sealed interface InstallProgress {
    /** [bytesDone]/[totalBytes] 는 압축 파일(받는 양) 기준. */
    data class Downloading(val bytesDone: Long, val totalBytes: Long) : InstallProgress
    data class Verifying(val filesDone: Int, val filesTotal: Int) : InstallProgress
}

internal sealed interface InstallOutcome {
    data class Installed(val marker: InstalledMarker) : InstallOutcome
    data class Failed(val reason: InstallFailure, val detail: String) : InstallOutcome
}

/**
 * 묶음 받기·검증·설치(ARCHITECTURE 2.8 "받기 절차" 1~5). 실행기(UIDT·WorkManager)와 무관한 순수 절차다.
 *
 * - 파일별 진행은 `download_file` 에 남아 앱이 죽어도 이어진다(PENDING → DOWNLOADED → EXTRACTED).
 * - 연결 끊김: 지수 백오프로 자동 재시도 3회(2·4·8초) 후 [InstallFailure.NETWORK]. 받은 부분은 남긴다.
 * - 해시 불일치(압축·원본): 그 파일을 지우고 1회 다시 받는다. 또 틀리면 [InstallFailure.CORRUPTED].
 * - 모든 파일이 확인되면 [commitVerified] 로 한 번에 설치(디버그 adb 주입도 같은 함수).
 */
internal class BundleInstaller(
    private val dirs: ModelDirs,
    private val dao: DownloadFileDao,
    private val fetcher: FileFetcher,
    private val freeBytes: () -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    fun installed(spec: BundleSpec): InstalledMarker? {
        val marker = InstalledMarker.read(dirs.bundle(spec.bundleId))?.takeIf { it.bundleId == spec.bundleId } ?: return null
        if (marker.manifestSha256 == InstalledMarker.UNKNOWN_HASH) return adoptLegacy(spec)
        return marker.takeIf { it.manifestSha256 == spec.manifestSha256() }
    }

    /**
     * 해시 없는 installed.json(초기 설치본)은 처음 읽을 때 한 번, 설치된 파일을 지금 manifest 의 크기·SHA-256 과 맞춰 본다.
     * 모두 맞으면 해시를 채워 다시 쓰고(다음부터는 바로 통과), 하나라도 다르거나 읽다 실패하면 "설치 안 됨"으로 본다.
     */
    @Synchronized
    private fun adoptLegacy(spec: BundleSpec): InstalledMarker? {
        val dir = dirs.bundle(spec.bundleId)
        val marker = InstalledMarker.read(dir) ?: return null
        if (marker.manifestSha256 != InstalledMarker.UNKNOWN_HASH) return marker.takeIf { it.manifestSha256 == spec.manifestSha256() }
        if (spec.files.isEmpty()) return null
        val t0 = clock()
        val ok = runCatching {
            spec.files.all { f ->
                val file = File(dir, f.path)
                file.isFile && file.length() == f.size && sha256Blocking(file) == f.sha256.lowercase()
            }
        }.getOrElse { e ->
            PotoqLog.w(TAG, e) { "legacy marker check failed" }
            false
        }
        PotoqLog.i(TAG) { "legacy marker without hash: files ${if (ok) "match" else "differ"} (${clock() - t0}ms)" }
        if (!ok) return null
        val upgraded = marker.copy(manifestSha256 = spec.manifestSha256())
        runCatching { upgraded.write(dir) }.onFailure { e -> PotoqLog.w(TAG, e) { "legacy marker rewrite failed" } }
        return upgraded
    }

    /** 받은 바이트(압축 기준). 진행 표시·취소 후 상태에 쓴다. */
    suspend fun partialBytes(spec: BundleSpec): Long {
        val rows = dao.forBundle(spec.bundleId).associateBy { it.path }
        return spec.files.sumOf { f -> doneBytes(f, rows[f.path]) }
    }

    suspend fun install(spec: BundleSpec, onProgress: (InstallProgress) -> Unit): InstallOutcome {
        installed(spec)?.let { return InstallOutcome.Installed(it) }
        if (spec.files.isEmpty()) return InstallOutcome.Failed(InstallFailure.UNKNOWN, "empty bundle")

        val rows = dao.forBundle(spec.bundleId).associateBy { it.path }.toMutableMap()
        val staged = spec.files.sumOf { f -> if (rows[f.path]?.state == FileState.EXTRACTED) f.size else 0L }
        if (freeBytes() < spec.installedBytes * 2 - staged) {
            return InstallOutcome.Failed(InstallFailure.STORAGE_FULL, "free ${freeBytes()}")
        }
        val total = spec.downloadBytes
        val finished = HashMap<String, Long>()
        spec.files.forEach { f ->
            finished[f.path] = if ((rows[f.path]?.state ?: FileState.PENDING) == FileState.PENDING) 0 else f.compressedSize
        }

        spec.files.forEachIndexed { index, file ->
            val base = { finished.filterKeys { it != file.path }.values.sum() }
            var row = rows[file.path] ?: DownloadFileEntity(file.path, spec.bundleId, 0, null, FileState.PENDING)
            var corruptRetries = 0
            while (row.state != FileState.EXTRACTED) {
                when (row.state) {
                    FileState.PENDING -> {
                        val result = fetchWithRetry(
                            spec = spec,
                            file = file,
                            etag = { row.etag },
                            onEtag = { e -> row = row.copy(etag = e).also { dao.upsert(it) } },
                            onBytes = { bytes -> onProgress(InstallProgress.Downloading(base() + bytes, total)) },
                        )
                        if (result is FetchResult.Failed) return InstallOutcome.Failed(result.failure.toInstallFailure(), result.detail)
                        val part = dirs.part(file)
                        if (part.length() != file.compressedSize || sha256(part) != file.compressedSha256.lowercase()) {
                            part.delete()
                            row = row.copy(state = FileState.PENDING, etag = null, bytesDone = 0).also { dao.upsert(it) }
                            if (corruptRetries++ >= 1) return InstallOutcome.Failed(InstallFailure.CORRUPTED, "${file.path} compressed hash")
                            continue
                        }
                        row = row.copy(state = FileState.DOWNLOADED, bytesDone = file.compressedSize).also { dao.upsert(it) }
                        finished[file.path] = file.compressedSize
                    }
                    FileState.DOWNLOADED -> {
                        onProgress(InstallProgress.Verifying(index, spec.files.size))
                        val ok = try {
                            extract(file)
                        } catch (e: IOException) {
                            false
                        }
                        if (!ok) {
                            dirs.part(file).delete()
                            dirs.extracted(file).delete()
                            row = row.copy(state = FileState.PENDING, etag = null, bytesDone = 0).also { dao.upsert(it) }
                            finished[file.path] = 0
                            if (corruptRetries++ >= 1) return InstallOutcome.Failed(InstallFailure.CORRUPTED, "${file.path} content hash")
                            continue
                        }
                        dirs.part(file).delete()
                        row = row.copy(state = FileState.EXTRACTED).also { dao.upsert(it) }
                    }
                    else -> row = row.copy(state = FileState.PENDING).also { dao.upsert(it) }
                }
            }
            // 이전 실행에서 EXTRACTED 였는데 파일이 사라졌으면 다시 받는다.
            if (dirs.extracted(file).length() != file.size) {
                dao.upsert(row.copy(state = FileState.PENDING, etag = null, bytesDone = 0))
                return install(spec, onProgress)
            }
        }
        onProgress(InstallProgress.Verifying(spec.files.size, spec.files.size))
        val marker = commitVerified(spec, spec.files.associateWith { dirs.extracted(it) }, InstalledMarker.SOURCE_DOWNLOAD)
        dao.clear()
        dirs.staging.deleteRecursively()
        return InstallOutcome.Installed(marker)
    }

    /** 연결 끊김이면 2·4·8초 쉬고 다시(최대 3회). 그동안 받은 부분은 유지되어 이어받는다. */
    private suspend fun fetchWithRetry(
        spec: BundleSpec,
        file: ModelFile,
        etag: () -> String?,
        onEtag: suspend (String?) -> Unit,
        onBytes: (Long) -> Unit,
    ): FetchResult {
        var backoff = INITIAL_BACKOFF_MS
        var retries = 0
        while (true) {
            val result = fetcher.fetch(spec, file.urls.first(), file.compressedSize, dirs.part(file), etag(), onEtag, onBytes)
            if (result !is FetchResult.Failed || result.failure != FetchFailure.TRANSIENT || retries >= MAX_RETRIES) return result
            retries++
            sleep(backoff)
            backoff *= 2
        }
    }

    /** 압축을 풀며 원본 크기·해시를 확인한다. 맞으면 `staging/extracted/` 에 남긴다. */
    private suspend fun extract(file: ModelFile): Boolean {
        val part = dirs.part(file)
        val dest = dirs.extracted(file)
        val (sha, size) = when (file.compression) {
            Compression.GZIP -> gunzipHashing(part, dest)
            Compression.NONE -> {
                dest.parentFile?.mkdirs()
                if (!part.renameTo(dest)) part.copyTo(dest, overwrite = true)
                sha256(dest) to dest.length()
            }
        }
        return size == file.size && sha == file.sha256.lowercase()
    }

    /**
     * 확인이 끝난 원본 파일들을 설치 폴더로 옮기고 `installed.json` 을 쓴다. `<id>.incoming` 에 모은 뒤
     * 이름 바꾸기로 교체하므로 중간에 죽어도 반쯤 설치된 폴더가 "설치됨"으로 보이지 않는다.
     * [sources] 는 [ModelFile] → 그 파일(이미 크기·해시 확인됨). 원본은 옮겨진다.
     */
    fun commitVerified(spec: BundleSpec, sources: Map<ModelFile, File>, source: String): InstalledMarker {
        val incoming = dirs.incoming(spec.bundleId).apply { deleteRecursively(); mkdirs() }
        sources.forEach { (file, src) ->
            val dest = File(incoming, file.path).apply { parentFile?.mkdirs() }
            if (!src.renameTo(dest)) {
                src.copyTo(dest, overwrite = true)
                src.delete()
            }
        }
        val marker = InstalledMarker(spec.bundleId, spec.manifestSha256(), source, clock())
        marker.write(incoming)
        val target = dirs.bundle(spec.bundleId)
        val retired = dirs.retired(spec.bundleId).apply { deleteRecursively() }
        if (target.exists() && !target.renameTo(retired)) target.deleteRecursively()
        if (!incoming.renameTo(target)) throw IOException("cannot move ${incoming.name} into place")
        retired.deleteRecursively()
        return marker
    }

    /** 설치본·받던 부분·진행 기록을 모두 지운다(다시 받기). */
    suspend fun clear(spec: BundleSpec) {
        dao.clear()
        dirs.staging.deleteRecursively()
        dirs.incoming(spec.bundleId).deleteRecursively()
        dirs.bundle(spec.bundleId).deleteRecursively()
    }

    private fun doneBytes(file: ModelFile, row: DownloadFileEntity?): Long = when (row?.state) {
        FileState.DOWNLOADED, FileState.EXTRACTED -> file.compressedSize
        else -> dirs.part(file).takeIf { it.exists() }?.length() ?: 0
    }

    private companion object {
        const val TAG = "Download"
    }
}

private const val INITIAL_BACKOFF_MS = 2_000L
private const val MAX_RETRIES = 3

internal fun FetchFailure.toInstallFailure(): InstallFailure = when (this) {
    FetchFailure.TRANSIENT -> InstallFailure.NETWORK
    FetchFailure.HOST_NOT_ALLOWED -> InstallFailure.HOST_NOT_ALLOWED
    FetchFailure.SERVER, FetchFailure.NOT_BINARY -> InstallFailure.SERVER
    FetchFailure.SIZE_MISMATCH -> InstallFailure.CORRUPTED
    FetchFailure.STORAGE -> InstallFailure.STORAGE_FULL
}

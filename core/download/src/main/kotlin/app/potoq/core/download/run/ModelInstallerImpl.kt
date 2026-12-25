package app.potoq.core.download.run

import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.download.InstallFailure
import app.potoq.core.download.InstallRequirements
import app.potoq.core.download.InstallState
import app.potoq.core.download.ModelInstaller
import app.potoq.core.download.ModelManifest
import app.potoq.core.download.StartResult
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.ModelDirs
import app.potoq.core.download.engine.sha256
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ModelInstaller](받기 예약·취소) + [ModelFiles](코어 A 에 설치본 알림) 구현.
 * 처음 만들어질 때 디스크(installed.json, download.db, 예약된 작업)로 상태를 복원한다.
 */
@Singleton
internal class ModelInstallerImpl @Inject constructor(
    private val installer: BundleInstaller,
    private val dirs: ModelDirs,
    private val store: InstallStateStore,
    private val scheduler: DownloadScheduler,
    private val specs: BundleSpecSource,
    private val publisher: InstalledBundlePublisher,
    @ApplicationScope private val scope: CoroutineScope,
) : ModelInstaller, ModelFiles {

    override val state: StateFlow<InstallState> get() = store.state
    override val installed: StateFlow<InstalledModelBundle?> get() = store.installed

    init {
        scope.launch(Dispatchers.IO) { restore() }
    }

    /** 디스크에서 상태를 다시 읽는다(앱 시작, 디버그 adb 주입 뒤). */
    suspend fun restore() = withContext(Dispatchers.IO) {
        val spec = specs.current()
        val marker = installer.installed(spec)
        publisher.publish()
        val current = store.state.value
        if (current is InstallState.Downloading || current is InstallState.Verifying) return@withContext
        store.state.value = when {
            marker != null -> InstallState.Installed(marker.bundleId, marker.installedAt, marker.source, marker.manifestSha256)
            else -> {
                val bytes = installer.partialBytes(spec)
                when (val metered = scheduler.pending()) {
                    null -> if (current is InstallState.Failed) current else InstallState.NotInstalled(bytes, spec.downloadBytes)
                    else -> InstallState.Queued(waitingForUnmetered = !metered, bytes, spec.downloadBytes)
                }
            }
        }
    }

    override fun requirements(): InstallRequirements {
        val spec = specs.current()
        val download = spec.downloadBytes.takeIf { it > 0 } ?: ModelManifest.DISPLAY_DOWNLOAD_BYTES
        val installedSize = spec.installedBytes.takeIf { it > 0 } ?: ModelManifest.DISPLAY_INSTALLED_BYTES
        return InstallRequirements(download, installedSize, freeBytes(dirs.root), spec.source())
    }

    override suspend fun start(allowMetered: Boolean): StartResult = withContext(Dispatchers.IO) {
        when (store.state.value) {
            is InstallState.Installed, is InstallState.Downloading, is InstallState.Verifying -> return@withContext StartResult.STARTED
            else -> Unit
        }
        val spec = specs.current()
        if (spec.files.isEmpty()) return@withContext StartResult.NO_BUNDLE
        if (freeBytes(dirs.root) < spec.installedBytes * 2) {
            store.state.value = InstallState.Failed(InstallFailure.STORAGE_FULL, installer.partialBytes(spec), spec.downloadBytes)
            return@withContext StartResult.STORAGE_FULL
        }
        val bytes = installer.partialBytes(spec)
        when (scheduler.schedule(allowMetered, spec.downloadBytes - bytes)) {
            DownloadScheduler.Path.REJECTED -> {
                store.state.value = InstallState.Failed(InstallFailure.SYSTEM_REJECTED, bytes, spec.downloadBytes)
                StartResult.SYSTEM_REJECTED
            }
            else -> {
                // 작업이 곧바로 시작되면 실행기가 Downloading 으로 바꾼다.
                if (store.state.value !is InstallState.Downloading) {
                    store.state.value = InstallState.Queued(waitingForUnmetered = !allowMetered, bytes, spec.downloadBytes)
                }
                StartResult.STARTED
            }
        }
    }

    override suspend fun cancel() = withContext(Dispatchers.IO) {
        scheduler.cancel()
        val spec = specs.current()
        if (store.state.value !is InstallState.Installed) {
            store.state.value = InstallState.NotInstalled(installer.partialBytes(spec), spec.downloadBytes)
        }
    }

    override suspend fun redownload(allowMetered: Boolean): StartResult {
        withContext(Dispatchers.IO) {
            scheduler.cancel()
            installer.clear(specs.current())
            publisher.publish()
            store.state.value = InstallState.NotInstalled()
        }
        return start(allowMetered)
    }

    override suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String) = withContext(Dispatchers.IO) {
        val bundle = store.installed.value ?: return@withContext
        val spec = specs.current()
        val file = File(bundle.root, asset.relativePath)
        val expected = spec.files.firstOrNull { it.path == asset.relativePath }
        val broken = when {
            !file.exists() -> true
            expected == null -> false // manifest 밖 항목(폴더 등): 해시로 판정할 수 없다
            else -> file.length() != expected.size || sha256(file) != expected.sha256.lowercase()
        }
        PotoqLog.w(TAG) { "reportUnusable $asset $problem broken=$broken: $detail" }
        if (!broken) return@withContext
        dirs.bundle(spec.bundleId).deleteRecursively()
        publisher.publish()
        store.state.value = InstallState.Failed(InstallFailure.CORRUPTED, 0, spec.downloadBytes)
    }

    private fun freeBytes(dir: File): Long {
        dir.mkdirs()
        return dir.usableSpace
    }

    private companion object {
        const val TAG = "Download"
    }
}

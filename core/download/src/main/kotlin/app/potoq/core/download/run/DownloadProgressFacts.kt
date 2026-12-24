package app.potoq.core.download.run

import app.potoq.core.download.engine.BundleInstaller
import javax.inject.Inject

/** 멈춘 뒤 상태에 넣을 받은 바이트·전체 바이트. */
internal class DownloadProgressFacts @Inject constructor(
    private val installer: BundleInstaller,
    private val specs: BundleSpecSource,
) {
    suspend fun bytesDone(): Long = installer.partialBytes(specs.current())
    fun totalBytes(): Long = specs.current().downloadBytes
}

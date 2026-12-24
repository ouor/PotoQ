package app.potoq.core.download.run

import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.TextEmbedQuant
import app.potoq.core.download.ModelManifest
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.ModelDirs
import javax.inject.Inject
import javax.inject.Singleton

/** 디스크의 installed.json 을 읽어 [InstallStateStore.installed](ModelFiles) 를 맞춘다. 받기·adb 주입·삭제 뒤에 부른다. */
@Singleton
internal class InstalledBundlePublisher @Inject constructor(
    private val installer: BundleInstaller,
    private val dirs: ModelDirs,
    private val store: InstallStateStore,
    private val specs: BundleSpecSource,
) {
    fun publish(): InstalledModelBundle? {
        val spec = specs.current()
        val marker = installer.installed(spec)
        val bundle = marker?.let {
            InstalledModelBundle(
                bundleId = it.bundleId,
                root = dirs.bundle(it.bundleId),
                manifestSha256 = it.manifestSha256,
                textEmbed = ModelManifest.textEmbed.let { q -> TextEmbedQuant(q.u16Scale, q.u16ZeroPoint) },
            )
        }
        store.installed.value = bundle
        return bundle
    }
}

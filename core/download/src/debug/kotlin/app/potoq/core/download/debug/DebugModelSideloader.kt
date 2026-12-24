package app.potoq.core.download.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.InstalledMarker
import app.potoq.core.download.engine.sha256
import app.potoq.core.download.run.BundleSpecSource
import app.potoq.core.download.run.ModelInstallerImpl
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 디버그 빌드 전용 모델 주입(ARCHITECTURE 2.8, ADR-0010). 릴리스 소스셋에는 이 코드가 없다.
 *
 * `/sdcard/Android/data/<pkg>/files/model-inbox/` 에 묶음 폴더 구조 그대로(압축 풀린 원본) 파일을 두면
 * manifest 의 크기·SHA-256 으로 검증하고, 다운로드와 **같은 설치 함수**([BundleInstaller.commitVerified])로
 * `noBackupFilesDir/models/<BUNDLE_ID>/` 에 설치한다. 결과(installed.json, ModelFiles.installed, 상태)도 다운로드와 같다.
 * 하나라도 없거나 틀리면 설치하지 않고 inbox 에 남긴 채 이유를 로그(`Potoq/Sideload`)로 남긴다.
 */
@Singleton
class DebugModelSideloader @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val installer: BundleInstaller,
    private val specs: BundleSpecSource,
    private val modelInstaller: ModelInstallerImpl,
) {
    data class Report(val verified: List<String>, val rejected: Map<String, String>, val missing: List<String>, val installed: Boolean)

    fun inbox(): File? = context.getExternalFilesDir(null)?.let { File(it, INBOX) }

    /** 디스크 I/O·해시 계산을 하므로 메인 스레드에서 부르지 않는다. */
    suspend fun importFromInbox(): Report {
        val spec = specs.current()
        if (spec.files.isEmpty()) {
            PotoqLog.w(TAG) { "manifest 파일 목록이 비어 있어 검증할 수 없습니다(코어 A 가 M1 에 채움). 주입하지 않습니다." }
            return Report(emptyList(), emptyMap(), emptyList(), installed = false)
        }
        val inbox = inbox()
        val verified = linkedMapOf<app.potoq.core.download.ModelFile, File>()
        val rejected = linkedMapOf<String, String>()
        val missing = mutableListOf<String>()
        for (file in spec.files) {
            val source = inbox?.let { File(it, file.path) }?.takeIf { it.isFile }
            if (source == null) {
                missing += file.path
                continue
            }
            when {
                source.length() != file.size -> rejected[file.path] = "크기 ${source.length()} != ${file.size}"
                sha256(source) != file.sha256.lowercase() -> rejected[file.path] = "SHA-256 불일치"
                else -> verified[file] = source
            }
        }
        val complete = rejected.isEmpty() && missing.isEmpty()
        if (complete) {
            installer.commitVerified(spec, verified, InstalledMarker.SOURCE_SIDELOAD)
            modelInstaller.restore()
        }
        PotoqLog.i(TAG) { "verified=${verified.size} rejected=${rejected.size} missing=${missing.size} installed=$complete" }
        rejected.forEach { (path, why) -> PotoqLog.w(TAG) { "rejected $path: $why" } }
        missing.forEach { PotoqLog.w(TAG) { "missing $it" } }
        return Report(verified.keys.map { it.path }, rejected, missing, complete)
    }

    private companion object {
        const val TAG = "Sideload"
        const val INBOX = "model-inbox"
    }
}

/** `adb shell am broadcast -a app.potoq.debug.SIDELOAD_MODELS -p app.potoq.debug` 로 깨운다. */
@AndroidEntryPoint
class DebugSideloadReceiver : BroadcastReceiver() {
    @Inject lateinit var sideloader: DebugModelSideloader

    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch(Dispatchers.IO) {
            try {
                sideloader.importFromInbox()
            } finally {
                pending.finish()
            }
        }
    }
}

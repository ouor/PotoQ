package app.potoq.core.download.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.download.ModelManifest
import java.io.File
import java.security.MessageDigest

/**
 * 디버그 빌드 전용 모델 주입(ARCHITECTURE 2.8, ADR-0010). 릴리스 소스셋에는 이 코드가 없다.
 *
 * `/sdcard/Android/data/<pkg>/files/model-inbox/` 에 묶음 폴더 구조 그대로 파일을 두면
 * [ModelManifest] 의 크기·SHA-256(풀린 원본 기준)으로 검증해 `noBackupFilesDir/models/<BUNDLE_ID>/` 로 옮기고,
 * 모든 파일이 갖춰지면 `installed.json` 을 쓴다. 검증에 실패한 파일은 inbox 에 남기고 이유를 로그로 남긴다.
 */
object DebugModelSideloader {
    private const val TAG = "Sideload"
    const val INBOX = "model-inbox"

    data class Report(val imported: List<String>, val rejected: Map<String, String>, val missing: List<String>, val installed: Boolean)

    fun inbox(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, INBOX) }

    fun installDir(context: Context) = File(context.noBackupFilesDir, "models/${ModelManifest.BUNDLE_ID}")

    /** 디스크 I/O·해시 계산을 하므로 메인 스레드에서 부르지 않는다. */
    fun importFromInbox(context: Context): Report {
        val inbox = inbox(context)
        val target = installDir(context)
        if (ModelManifest.files.isEmpty()) {
            PotoqLog.w(TAG) { "ModelManifest.files 가 비어 있어 검증할 수 없습니다(코어 A 가 M1 에 채움). 주입하지 않습니다." }
            return Report(emptyList(), emptyMap(), emptyList(), installed = false)
        }
        val imported = mutableListOf<String>()
        val rejected = linkedMapOf<String, String>()
        for (file in ModelManifest.files) {
            val source = inbox?.let { File(it, file.path) }?.takeIf { it.isFile } ?: continue
            val reason = when {
                source.length() != file.size -> "크기 ${source.length()} != ${file.size}"
                !sha256(source).equals(file.sha256, ignoreCase = true) -> "SHA-256 불일치"
                else -> null
            }
            if (reason != null) {
                rejected[file.path] = reason
                continue
            }
            val dest = File(target, file.path).apply { parentFile?.mkdirs() }
            if (!source.renameTo(dest)) {
                source.copyTo(dest, overwrite = true)
                source.delete()
            }
            imported += file.path
        }
        val missing = ModelManifest.files.filterNot { File(target, it.path).isFile }.map { it.path }
        val installed = missing.isEmpty()
        if (installed) {
            File(target, "installed.json").writeText(
                """{"bundleId":"${ModelManifest.BUNDLE_ID}","source":"adb-sideload","installedAt":${System.currentTimeMillis()}}""",
            )
        }
        PotoqLog.i(TAG) { "imported=${imported.size} rejected=${rejected.size} missing=${missing.size} installed=$installed" }
        rejected.forEach { (path, why) -> PotoqLog.w(TAG) { "rejected $path: $why" } }
        return Report(imported, rejected, missing, installed)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** `adb shell am broadcast -a app.potoq.debug.SIDELOAD_MODELS -p app.potoq.debug` 로 깨운다. */
class DebugSideloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                DebugModelSideloader.importFromInbox(context.applicationContext)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

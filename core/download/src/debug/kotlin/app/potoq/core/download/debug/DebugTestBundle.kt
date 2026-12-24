package app.potoq.core.download.debug

import android.content.Context
import app.potoq.core.download.BundleSpec
import app.potoq.core.download.Compression
import app.potoq.core.download.ModelFile
import app.potoq.core.download.ModelManifest
import app.potoq.core.common.log.PotoqLog
import org.json.JSONObject
import java.io.File

/**
 * 디버그 전용 로컬 시험 묶음. 실제 서버(GitHub Releases)가 생기기 전에 받기 경로 전체(UIDT·이어받기·해시·설치·기록)를
 * 기기에서 돌려 보려고 쓴다. PC 의 `scripts/dev/model-test-server.py` 가 묶음을 만들어 서버를 띄우고
 * `adb reverse` 와 함께 `files/download-test/bundle.json` 을 기기에 놓는다. 파일을 지우면 원래 manifest 로 돌아간다.
 * 평문 http 는 127.0.0.1 만 허용된다(src/debug 네트워크 보안 설정).
 */
object DebugTestBundle {
    /** 앱 내부 `files/download-test/bundle.json`(adb `run-as` 로 넣는다. 외부 폴더에 adb 로 넣은 파일은 앱이 못 읽는 경우가 있다). */
    fun file(context: Context): File? = File(context.filesDir, "download-test/bundle.json")

    fun specOrManifest(context: Context): BundleSpec =
        file(context)?.takeIf { it.isFile }?.let { f ->
            runCatching { parse(f.readText()) }
                .onFailure { e -> PotoqLog.w("Download", e) { "test bundle unreadable" } }
                .getOrNull()
        } ?: ModelManifest.bundle

    internal fun parse(json: String): BundleSpec {
        val root = JSONObject(json)
        val hosts = root.getJSONArray("allowedHosts").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
        val files = root.getJSONArray("files").let { a ->
            (0 until a.length()).map { i ->
                val f = a.getJSONObject(i)
                ModelFile(
                    path = f.getString("path"),
                    size = f.getLong("size"),
                    sha256 = f.getString("sha256"),
                    urls = listOf(f.getString("url")),
                    compression = Compression.valueOf(f.getString("compression")),
                    compressedSize = f.getLong("compressedSize"),
                    compressedSha256 = f.getString("compressedSha256"),
                )
            }
        }
        return BundleSpec(root.getString("bundleId"), files, hosts, requireHttps = false)
    }
}

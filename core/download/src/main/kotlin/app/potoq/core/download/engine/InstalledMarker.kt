package app.potoq.core.download.engine

import java.io.File

/**
 * `installed.json`. 다운로드와 디버그 adb 주입이 같은 형식으로 쓴다. 이 파일이 있고 manifest 해시가 같아야 "설치됨".
 * 의존성을 늘리지 않으려고 고정 형식 JSON 을 직접 읽고 쓴다(값에 따옴표·역슬래시가 들어가지 않는다).
 */
internal data class InstalledMarker(
    val bundleId: String,
    val manifestSha256: String,
    val source: String,
    val installedAt: Long,
) {
    fun write(dir: File) {
        File(dir, FILE).writeText(
            """{"bundleId":"$bundleId","manifestSha256":"$manifestSha256","source":"$source","installedAt":$installedAt}""",
        )
    }

    companion object {
        const val FILE = "installed.json"
        const val SOURCE_DOWNLOAD = "download"
        const val SOURCE_SIDELOAD = "adb-sideload"

        /** installed.json 에 manifestSha256 이 없음(초기 설치본). */
        const val UNKNOWN_HASH = ""

        fun read(dir: File): InstalledMarker? {
            val text = File(dir, FILE).takeIf { it.isFile }?.readText() ?: return null
            fun str(key: String) = Regex(""""$key"\s*:\s*"([^"]*)"""").find(text)?.groupValues?.get(1)
            val at = Regex(""""installedAt"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toLongOrNull()
            return InstalledMarker(
                bundleId = str("bundleId") ?: return null,
                // 해시를 남기기 전(초기) 설치본: 지우지 않고 [UNKNOWN_HASH] 로 읽어 [BundleInstaller.installed] 가 다시 확인한다.
                manifestSha256 = str("manifestSha256")?.takeIf { it.isNotEmpty() } ?: UNKNOWN_HASH,
                source = str("source") ?: "unknown",
                installedAt = at ?: 0,
            )
        }
    }
}

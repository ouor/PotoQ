package app.potoq.core.download

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

/**
 * 받을 묶음 하나. 실제 앱은 [ModelManifest.bundle] 하나뿐이고, 시험(로컬 서버)만 다른 값을 쓴다.
 *
 * @property allowedHosts 요청·리다이렉트 홉마다 검사하는 호스트 허용 목록(2.8).
 * @property requireHttps true 면 http 주소·리다이렉트를 거부한다. false 는 로컬 시험 전용.
 */
data class BundleSpec(
    val bundleId: String,
    val files: List<ModelFile>,
    val allowedHosts: Set<String>,
    val requireHttps: Boolean = true,
) {
    val downloadBytes: Long get() = files.sumOf { it.compressedSize }
    val installedBytes: Long get() = files.sumOf { it.size }

    /** installed.json 에 남겨 설치본과 manifest 가 같은지 확인한다(파일 목록·크기·해시만 반영, 주소는 제외). */
    fun manifestSha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(bundleId.toByteArray())
        files.sortedBy { it.path }.forEach { f -> digest.update("\n${f.path}|${f.size}|${f.sha256.lowercase()}".toByteArray()) }
        return digest.digest().toHex()
    }

    /**
     * 받는 곳(2B-17). [BundleSource.host] 는 첫 요청이 가는 호스트(파일마다 첫 주소의 호스트, 모두 같다).
     * [BundleSource.sha256sums] 는 받는 파일들에 `sha256sum` 을 이름순(C 정렬)으로 돌린 출력과 같은 글이고,
     * [BundleSource.sha256] 은 그 글의 SHA-256 이다. 릴리스에 같은 글을 SHA256SUMS 로 올리면 `sha256sum SHA256SUMS` 가 같다.
     */
    fun source(): BundleSource {
        val first = files.mapNotNull { it.urls.firstOrNull()?.toHttpUrlOrNull() }
        val host = first.firstOrNull()?.host.orEmpty()
        val version = first.firstOrNull()?.pathSegments?.let { seg ->
            val i = seg.indexOf("download")
            if (i > 0 && seg.getOrNull(i - 1) == "releases") seg.getOrNull(i + 1) else null
        } ?: bundleId
        val sums = first.zip(files) { url, f -> url.pathSegments.last() to f.compressedSha256.lowercase() }
            .sortedWith { a, b -> compareBytes(a.first, b.first) }
            .joinToString("") { (name, sha) -> "$sha  $name\n" }
        val sha = if (sums.isEmpty()) "" else MessageDigest.getInstance("SHA-256").digest(sums.toByteArray()).toHex()
        return BundleSource(host, (allowedHosts - host).sorted(), version, sha, sums)
    }

    private fun compareBytes(a: String, b: String): Int {
        val x = a.toByteArray()
        val y = b.toByteArray()
        for (i in 0 until minOf(x.size, y.size)) {
            val d = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return x.size - y.size
    }
}

/**
 * 받는 곳과 판(2B-17). [redirectHosts] 는 리다이렉트로 갈 수 있는 나머지 허용 호스트.
 * [version] 은 릴리스 태그(`models-v1`), 주소에서 못 찾으면 묶음 id.
 */
data class BundleSource(
    val host: String,
    val redirectHosts: List<String>,
    val version: String,
    val sha256: String,
    val sha256sums: String,
)

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

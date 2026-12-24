package app.potoq.core.download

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
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

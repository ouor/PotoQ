package app.potoq.core.download

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import java.security.MessageDigest

/** 2B-17: 받는 곳 호스트·판·해시. 해시는 받는 파일에 `sha256sum` 을 이름순으로 돌린 출력의 SHA-256 이다. */
class BundleSourceTest {
    private fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun file(name: String, gzSha: String) = ModelFile(
        "x/$name", 1, "0".repeat(64), listOf("https://github.com/o/potoq/releases/download/models-v9/$name.gz"), Compression.GZIP, 1, gzSha,
    )

    @Test fun sumsMatchSha256sumOutputInNameOrder() {
        val spec = BundleSpec("b", listOf(file("b", "B".repeat(64)), file("a", "a".repeat(64)), file("B", "c".repeat(64))), setOf("github.com", "objects.githubusercontent.com"))
        val source = spec.source()
        val want = "${"c".repeat(64)}  B.gz\n${"a".repeat(64)}  a.gz\n${"b".repeat(64)}  b.gz\n"
        assertThat(source.sha256sums).isEqualTo(want)
        assertThat(source.sha256).isEqualTo(sha(want))
        assertThat(source.host).isEqualTo("github.com")
        assertThat(source.redirectHosts).containsExactly("objects.githubusercontent.com")
        assertThat(source.version).isEqualTo("models-v9")
    }

    @Test fun realManifestComesFromOneHostAndOneRelease() {
        val bundle = ModelManifest.bundle
        val source = bundle.source()
        assertThat(bundle.files.map { it.urls.first().toHttpUrl().host }.toSet()).containsExactly(source.host)
        assertThat(source.host).isEqualTo("github.com")
        assertThat(source.version).isEqualTo("models-v1")
        assertThat(source.redirectHosts).containsExactly("objects.githubusercontent.com", "release-assets.githubusercontent.com").inOrder()
        val lines = source.sha256sums.lines().filter { it.isNotEmpty() }
        assertThat(lines).hasSize(bundle.files.size)
        lines.forEach { assertThat(it).matches("[0-9a-f]{64}  \\S+\\.gz") }
        assertThat(source.sha256).matches("[0-9a-f]{64}")
    }

    @Test fun emptyBundleHasNoHash() {
        val source = BundleSpec("b", emptyList(), setOf("github.com")).source()
        assertThat(source.sha256).isEmpty()
        assertThat(source.host).isEmpty()
        assertThat(source.version).isEqualTo("b")
    }
}

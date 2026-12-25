package app.potoq.core.download

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.security.MessageDigest
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 2B-17 끝까지: 찾기 기능 화면이 보여 주는 해시(ModelManifest.bundle.source().sha256) = 릴리스에 올리는 SHA256SUMS 의 `sha256sum`.
 * SHA256SUMS 는 tools/model-bundle/write_sha256sums.py 가 디스크의 .gz 로 만든다(models/ 는 git 밖이라 없으면 건너뛴다).
 * 묶음을 다시 만들고 ModelManifest.kt 를 붙여넣지 않았으면 여기서 깨진다.
 */
class ReleaseSha256SumsTest {
    private fun sums(): File? {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, "models/${ModelManifest.BUNDLE_ID}.dist/SHA256SUMS")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        return null
    }

    @Test fun shownHashEqualsSha256sumOfReleaseSums() {
        val file = sums()
        assumeTrue("SHA256SUMS 없음(tools/model-bundle/write_sha256sums.py)", file != null)
        val bytes = file!!.readBytes()
        val source = ModelManifest.bundle.source()
        assertThat(source.sha256sums).isEqualTo(String(bytes, Charsets.UTF_8))
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertThat(source.sha256).isEqualTo(sha)
    }
}

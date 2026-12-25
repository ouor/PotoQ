package app.potoq.core.download.engine

import app.potoq.core.download.toHex
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

private const val BUFFER = 1 shl 20

/** 파일 SHA-256(소문자 16진수). 취소를 지킨다. */
internal suspend fun sha256(file: File): String = file.inputStream().use { copyHashing(it, null) }.first

/** [sha256] 의 블로킹판. 코루틴 밖(설치 확인)에서 쓴다. */
internal fun sha256Blocking(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER)
    file.inputStream().use { input ->
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().toHex()
}

/** gzip 을 풀어 [dest] 에 쓰면서 풀린 내용의 SHA-256 과 크기를 돌려준다. */
internal suspend fun gunzipHashing(source: File, dest: File): Pair<String, Long> {
    dest.parentFile?.mkdirs()
    return GZIPInputStream(source.inputStream().buffered(BUFFER), BUFFER).use { input ->
        dest.outputStream().buffered(BUFFER).use { out -> copyHashing(input, out) }
    }
}

private suspend fun copyHashing(input: InputStream, out: OutputStream?): Pair<String, Long> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER)
    var total = 0L
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
        out?.write(buffer, 0, n)
        total += n
        currentCoroutineContext().ensureActive()
    }
    return digest.digest().toHex() to total
}

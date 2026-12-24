package app.potoq.core.database.media

import java.security.MessageDigest

/**
 * `media_sig`(ARCHITECTURE 4.1): 상대 경로 + 파일명 + 크기 + 촬영 시각의 해시.
 * MediaStore `_id` 가 바뀌어도(다른 앱 휴지통 복원, 재스캔) 같은 파일이면 같은 값이라 사용자 데이터를 다시 잇는다.
 * 16자 16진수(SHA-1 앞 8바이트). 저장 형식이라 계산 방법을 바꾸면 안 된다.
 */
object MediaSignatures {
    fun of(relativePath: String?, displayName: String?, sizeBytes: Long?, dateTaken: Long?): String {
        val text = buildString {
            append(relativePath.orEmpty()).append('\u0000')
            append(displayName.orEmpty()).append('\u0000')
            append(sizeBytes ?: -1).append('\u0000')
            append(dateTaken ?: -1)
        }
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                val b = digest[i].toInt() and 0xff
                append(HEX[b ushr 4]).append(HEX[b and 0x0f])
            }
        }
    }

    private val HEX = "0123456789abcdef".toCharArray()
}

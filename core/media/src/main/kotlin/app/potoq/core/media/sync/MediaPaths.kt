package app.potoq.core.media.sync

import app.potoq.core.database.media.SourceCodes

/**
 * 경로 규칙(순수 함수, ARCHITECTURE 2.6·4.2). MediaStore `RELATIVE_PATH`(예: "DCIM/Camera/")와 파일명만 본다.
 */
object MediaPaths {
    /**
     * 동기화에서 뺄 경로: `Android/` 아래(삼성 휴지통 `.Trash` 포함), 점(.)으로 시작하는 숨김 폴더.
     * `IS_PENDING`·`IS_TRASHED` 는 MediaStore 기본 조회가 이미 뺀다.
     */
    fun isExcluded(relativePath: String?): Boolean {
        if (relativePath.isNullOrEmpty()) return false
        if (relativePath.startsWith("Android/", ignoreCase = true)) return true
        return relativePath.split('/').any { it.startsWith('.') }
    }

    /** 출처(S-05 칩). 삼성·카카오·기본 Android 폴더 이름 기준. */
    fun sourceOf(relativePath: String?): Int {
        val path = relativePath.orEmpty()
        return when {
            path.contains("Screenshots", ignoreCase = true) || path.contains("Screen captures", ignoreCase = true) -> SourceCodes.SCREENSHOT
            path.contains("KakaoTalk", ignoreCase = true) -> SourceCodes.KAKAO
            path.startsWith("DCIM/Camera", ignoreCase = true) || path.startsWith("DCIM/100", ignoreCase = true) -> SourceCodes.CAMERA
            path.startsWith("Download", ignoreCase = true) -> SourceCodes.DOWNLOAD
            else -> SourceCodes.OTHER
        }
    }

    /**
     * 스크린샷 파일명의 앱 이름(A-04). 삼성 `Screenshot_20231201_123456_KakaoTalk.jpg`,
     * Pixel `Screenshot_20231201-123456_Chrome.png`. 앱 이름이 없으면 null.
     */
    fun screenshotApp(displayName: String?): String? {
        val name = displayName ?: return null
        return SCREENSHOT_NAME.matchEntire(name)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
    }

    private val SCREENSHOT_NAME = Regex("""^Screenshot_\d{8}[-_]\d{6}(?:\d{0,3})?_(.+?)\.[A-Za-z0-9]+$""")
}

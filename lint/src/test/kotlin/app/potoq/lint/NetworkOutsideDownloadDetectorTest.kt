package app.potoq.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestMode
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

/** 네트워크 API 는 `app.potoq.core.download` 패키지에서만(ADR-0007). */
class NetworkOutsideDownloadDetectorTest : LintDetectorTest() {
    override fun getDetector(): Detector = NetworkOutsideDownloadDetector()

    override fun getIssues(): List<Issue> = listOf(NetworkOutsideDownloadDetector.ISSUE)

    fun testUrlConnectionOutsideDownloadIsError() {
        lint().allowMissingSdk().files(
            kotlin(
                """
                package app.potoq.feature.search

                import java.net.URL

                fun leak() = URL("https://example.com").openConnection()
                """,
            ).indented(),
        ).run().expectErrorCount(1)
    }

    fun testSocketImportOutsideDownloadIsError() {
        lint().allowMissingSdk().files(
            kotlin(
                """
                package app.potoq.core.media

                import java.net.Socket

                fun s(): Socket? = null
                """,
            ).indented(),
        // 이 규칙은 import 줄도 잡는다: 별칭 시험 모드가 import 를 하나 더 넣으면 오류도 하나 더 나온다(의도된 동작).
        ).skipTestModes(TestMode.IMPORT_ALIAS).run().expectErrorCount(1)
    }

    fun testDownloadPackageIsAllowed() {
        lint().allowMissingSdk().files(
            kotlin(
                """
                package app.potoq.core.download.engine

                import java.net.Socket
                import java.net.URL

                fun ok(): Socket? { URL("https://example.com").openConnection(); return null }
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testUrlParsingIsFine() {
        lint().allowMissingSdk().files(
            kotlin(
                """
                package app.potoq.feature.viewer

                fun host(u: java.net.URL) = u.host
                """,
            ).indented(),
        ).run().expectClean()
    }
}

package app.potoq.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

/** android.util.Log 는 PotoqLog 로(ADR-0012). SDK 없이 돌리려고 Log 뼈대를 함께 넣는다. */
class DirectLogDetectorTest : LintDetectorTest() {
    override fun getDetector(): Detector = DirectLogDetector()

    override fun getIssues(): List<Issue> = listOf(DirectLogDetector.ISSUE)

    private val logStub = java(
        """
        package android.util;
        public final class Log {
            public static int i(String tag, String msg) { return 0; }
            public static int println(int priority, String tag, String msg) { return 0; }
        }
        """,
    ).indented()

    fun testDirectLogIsError() {
        lint().allowMissingSdk().files(
            logStub,
            kotlin(
                """
                package app.potoq.core.media

                import android.util.Log

                fun f() { Log.i("t", "m") }
                """,
            ).indented(),
        ).run().expectErrorCount(1)
    }

    fun testSuppressedSinkIsAllowed() {
        lint().allowMissingSdk().files(
            logStub,
            kotlin(
                """
                package app.potoq

                import android.util.Log

                @Suppress("PotoqDirectLog")
                object Sink { fun f() { Log.println(4, "t", "m") } }
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testOtherLogClassesAreFine() {
        lint().allowMissingSdk().files(
            kotlin(
                """
                package app.potoq.core.media

                object Log { fun i(t: String, m: String) = Unit }

                fun f() { Log.i("t", "m") }
                """,
            ).indented(),
        ).run().expectClean()
    }
}

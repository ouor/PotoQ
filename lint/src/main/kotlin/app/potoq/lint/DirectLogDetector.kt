package app.potoq.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement

/**
 * 우리 코드에서 `android.util.Log` 를 바로 부르면 오류(ADR-0012 4·5). `PotoqLog` 를 쓴다: 수준 미달이면 메시지를 만들지 않고,
 * 릴리스·벤치마크에서는 아무것도 남기지 않는다. 예외는 디버그 logcat sink 하나(`@Suppress("PotoqDirectLog")`).
 * 바이트코드 검사(verifyNetworkIsolation, release·benchmark)도 같은 규칙을 본다.
 */
class DirectLogDetector : Detector(), SourceCodeScanner {
    override fun getApplicableUastTypes(): List<Class<out UElement>> = listOf(UCallExpression::class.java)

    override fun createUastHandler(context: JavaContext) = object : UElementHandler() {
        override fun visitCallExpression(node: UCallExpression) {
            val method = node.resolve() ?: return
            if (method.containingClass?.qualifiedName != "android.util.Log") return
            context.report(ISSUE, node, context.getLocation(node), "`android.util.Log.${method.name}` 대신 `PotoqLog` 를 쓰세요(ADR-0012).")
        }
    }

    companion object {
        val ISSUE: Issue = Issue.create(
            id = "PotoqDirectLog",
            briefDescription = "android.util.Log 직접 사용",
            explanation = "로그는 PotoqLog 로만 남깁니다. 수준 조절과 릴리스 무출력(ADR-0012)을 지키기 위해서입니다.",
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = Implementation(DirectLogDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}

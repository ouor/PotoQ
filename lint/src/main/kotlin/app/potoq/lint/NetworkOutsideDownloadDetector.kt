package app.potoq.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiClass
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UImportStatement

/**
 * `:core:download`(패키지 `app.potoq.core.download`) 밖에서 네트워크 API를 쓰면 오류 (ADR-0007, ARCHITECTURE 6장).
 * 목록은 build-logic `NetworkApis`(바이트코드 검사)와 같게 유지한다.
 */
class NetworkOutsideDownloadDetector : Detector(), SourceCodeScanner {

    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(UCallExpression::class.java, UImportStatement::class.java)

    override fun createUastHandler(context: JavaContext) = object : com.android.tools.lint.client.api.UElementHandler() {
        override fun visitImportStatement(node: UImportStatement) {
            if (context.isAllowed()) return
            val name = node.importReference?.asSourceString() ?: return
            if (isNetworkType(name) || NETWORK_LIBRARY_PREFIXES.any { name.startsWith(it) }) {
                context.report(ISSUE, node, context.getLocation(node), message(name))
            }
        }

        override fun visitCallExpression(node: UCallExpression) {
            if (context.isAllowed()) return
            val method = node.resolve() ?: return
            val owner: PsiClass = method.containingClass ?: return
            val ownerName = owner.qualifiedName ?: return
            val hit = when {
                isNetworkType(ownerName) -> ownerName
                ownerName == "java.net.URL" && method.name in URL_METHODS -> "java.net.URL.${method.name}"
                NETWORK_LIBRARY_PREFIXES.any { ownerName.startsWith(it) } -> ownerName
                else -> null
            } ?: return
            context.report(ISSUE, node, context.getLocation(node), message(hit))
        }
    }

    private fun JavaContext.isAllowed(): Boolean {
        val pkg = uastFile?.packageName ?: return false
        return pkg == ALLOWED_PACKAGE || pkg.startsWith("$ALLOWED_PACKAGE.")
    }

    private fun message(api: String) =
        "`$api` 는 `:core:download` 밖에서 쓸 수 없습니다. 네트워크는 모델 다운로드에만 씁니다(ADR-0007)."

    companion object {
        private const val ALLOWED_PACKAGE = "app.potoq.core.download"
        private val TYPES = setOf(
            "java.net.Socket", "java.net.ServerSocket", "java.net.DatagramSocket", "java.net.MulticastSocket",
            "java.net.URLConnection", "java.net.HttpURLConnection", "java.net.JarURLConnection",
            "javax.net.SocketFactory", "javax.net.ssl.SSLSocketFactory", "javax.net.ssl.SSLSocket",
            "javax.net.ssl.HttpsURLConnection",
            "java.nio.channels.SocketChannel", "java.nio.channels.ServerSocketChannel",
            "java.nio.channels.DatagramChannel", "java.nio.channels.AsynchronousSocketChannel",
            "android.webkit.WebView",
        )
        private val TYPE_PREFIXES = listOf("java.net.http.", "android.net.http.")
        private val URL_METHODS = setOf("openConnection", "openStream", "getContent")
        private val NETWORK_LIBRARY_PREFIXES = listOf("okhttp3.", "retrofit2.", "io.ktor.", "org.chromium.net.")

        private fun isNetworkType(name: String) = name in TYPES || TYPE_PREFIXES.any { name.startsWith(it) }

        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "PotoqNetworkOutsideDownload",
            briefDescription = "네트워크 API는 :core:download 에서만",
            explanation = "Potoq는 모델 다운로드 외 네트워크 연결이 0건이어야 한다. 소켓·URL 연결·WebView·HTTP " +
                "클라이언트는 `app.potoq.core.download` 패키지에서만 쓴다.",
            category = Category.SECURITY,
            priority = 10,
            severity = Severity.ERROR,
            implementation = Implementation(NetworkOutsideDownloadDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}

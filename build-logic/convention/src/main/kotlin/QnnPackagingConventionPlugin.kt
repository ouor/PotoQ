import app.potoq.buildlogic.QnnPackaging
import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/** QNN so 포장 규칙([QnnPackaging]). Android 플러그인 뒤에 적용한다. */
class QnnPackagingConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            listOf("com.android.application", "com.android.library").forEach { id ->
                pluginManager.withPlugin(id) { QnnPackaging.configure(extensions.getByType(CommonExtension::class.java)) }
            }
        }
    }
}

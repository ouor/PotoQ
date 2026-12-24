package app.potoq.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.lib(alias: String) = findLibrary(alias).get()

/** `:core:media` → `app.potoq.core.media` (ARCHITECTURE 3.3 네임스페이스 규칙). */
internal val Project.potoqNamespace: String
    get() = "app.potoq" + path.replace(':', '.').replace('-', '_')

internal fun String.capitalized(): String = replaceFirstChar { it.uppercase() }

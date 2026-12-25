package app.potoq.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * 모듈 의존 규칙 (ARCHITECTURE 3.2). 이 표가 규칙의 유일한 원본이다.
 *
 * - 값 = 그 모듈이 **직접** 의존해도 되는 프로젝트 모듈(main 변형의 compile/runtime classpath 기준).
 *   테스트 구성(test, androidTest)은 검사하지 않는다(:core:testing 사용 허용).
 * - 모든 모듈이 자기 직접 의존만 검사하므로 그래프 전체가 규칙을 지킨다(isolated projects 호환).
 * - 표에 없는 모듈은 실패한다: 새 모듈 = ARCHITECTURE 3.1 표 갱신 + 아키텍트 리뷰(규칙 5).
 */
internal object ModuleRules {
    private const val MODEL = ":core:model"
    private const val COMMON = ":core:common"
    private const val DOMAIN = ":core:domain"
    private const val NAVIGATION = ":core:navigation"
    private const val DESIGNSYSTEM = ":core:designsystem"
    private const val UI = ":core:ui"
    private const val DATABASE = ":core:database"
    private const val MEDIA = ":core:media"
    private const val ML = ":core:ml"
    private const val INDEX = ":core:index"
    private const val ANALYSIS = ":core:analysis"
    const val DOWNLOAD = ":core:download"
    private const val SETTINGS = ":core:settings"
    private const val DATA = ":core:data"

    /** 규칙 1: feature는 이 core 모듈만, feature끼리 금지. */
    private val FEATURE_ALLOWED = setOf(DOMAIN, MODEL, UI, DESIGNSYSTEM, COMMON, NAVIGATION)

    /** null = 제한 없음(:app은 DI 루트라 모든 모듈을 조합한다). */
    private val table: Map<String, Set<String>?> = mapOf(
        ":app" to null,
        ":benchmark" to emptySet(),
        MODEL to emptySet(),
        COMMON to emptySet(),
        DOMAIN to setOf(MODEL, COMMON),
        NAVIGATION to emptySet(),
        DESIGNSYSTEM to emptySet(),
        UI to setOf(DESIGNSYSTEM, DOMAIN, MODEL, COMMON),
        DATABASE to setOf(MODEL, COMMON),
        MEDIA to setOf(DATABASE, MODEL, COMMON),
        ML to setOf(MODEL, COMMON),
        INDEX to setOf(DATABASE, ML, MODEL, COMMON),
        ANALYSIS to setOf(ML, INDEX, MEDIA, DATABASE, MODEL, COMMON),
        DOWNLOAD to setOf(COMMON),
        SETTINGS to setOf(MODEL, COMMON),
        DATA to setOf(DOMAIN, DATABASE, MEDIA, INDEX, ML, ANALYSIS, DOWNLOAD, SETTINGS, MODEL, COMMON),
        ":core:testing" to setOf(DOMAIN, MODEL, COMMON),
    )

    sealed interface Allowed {
        data object Any : Allowed
        data class Only(val paths: Set<String>) : Allowed
        data object Unknown : Allowed
    }

    fun allowedFor(path: String): Allowed = when {
        path.startsWith(":feature:") -> Allowed.Only(FEATURE_ALLOWED)
        path !in table -> Allowed.Unknown
        else -> table.getValue(path)?.let { Allowed.Only(it) } ?: Allowed.Any
    }

    /**
     * 규칙 4·6장: 네트워크·수집 라이브러리(`group:name`). `:core:download` 밖 어떤 구성에도 나오면 실패.
     * okio는 네트워크 코드가 아니므로(Coil이 씀) 목록에 없다.
     */
    val forbiddenModules: List<Regex> = listOf(
        "com\\.squareup\\.okhttp3:.*",
        "com\\.squareup\\.okhttp:.*",
        "com\\.squareup\\.retrofit2:.*",
        "io\\.ktor:.*",
        "org\\.chromium\\.net:.*",
        "com\\.android\\.volley:.*",
        "io\\.grpc:.*",
        "org\\.apache\\.httpcomponents.*:.*",
        "io\\.coil-kt.*:coil-network.*",
        "com\\.google\\.firebase:.*",
        "com\\.google\\.android\\.gms:.*",
        "com\\.google\\.mlkit:.*",
        "com\\.google\\.android\\.datatransport:.*",
        "com\\.google\\.android\\.play:.*",
        "io\\.sentry:.*",
        "com\\.bugsnag:.*",
        "com\\.crashlytics.*:.*",
        "com\\.appsflyer:.*",
        "com\\.amplitude:.*",
        "com\\.mixpanel.*:.*",
        "com\\.facebook\\.android:.*",
        // r4 11.1: ORT AAR(Java 바인딩·텔레메트리 provider)은 의존성으로 넣지 않는다. :core:ml 은 so·헤더만 추출한다.
        "com\\.microsoft\\.onnxruntime:.*",
    ).map(::Regex)

    /** `:core:download` 안에서만 허용되는 금지 목록 예외. */
    val allowedInDownload: List<Regex> = listOf("com\\.squareup\\.okhttp3:okhttp(-jvm|-android)?").map(::Regex)

    /** 규칙 1: [self] 의 직접 프로젝트 의존 [direct] 중 표에 없는 것(테스트 대상 순수 함수). */
    fun projectViolations(self: String, direct: Collection<String>): List<String> = when (val allowed = allowedFor(self)) {
        Allowed.Any -> emptyList()
        Allowed.Unknown -> listOf(
            "$self 는 모듈 규칙 표에 없습니다. 새 모듈은 ARCHITECTURE 3.1 표 갱신 + 아키텍트 리뷰 후 " +
                "build-logic ModuleRules.table 에 추가하세요.",
        )
        is Allowed.Only -> direct.filterNot { it in allowed.paths }.map {
            "$self → $it 의존은 금지입니다(허용: ${allowed.paths.sorted().ifEmpty { listOf("없음") }})."
        }
    }

    /** 규칙 2: 도달한 외부 모듈(`group:name` → 경로) 중 금지 좌표(테스트 대상 순수 함수). */
    fun libraryViolations(self: String, reached: Map<String, String>, configuration: String): List<String> {
        val isDownload = self == DOWNLOAD
        return reached.mapNotNull { (coordinate, trail) ->
            val forbidden = forbiddenModules.any { it.matches(coordinate) }
            val exempt = isDownload && allowedInDownload.any { it.matches(coordinate) }
            if (forbidden && !exempt) {
                "네트워크·수집 라이브러리 $coordinate 가 $configuration 에 있습니다: $trail (네트워크 코드는 :core:download 에만, ADR-0007)."
            } else {
                null
            }
        }
    }
}

/**
 * 한 모듈의 한 구성(configuration)을 검사한다. 각 모듈이 자기 자신만 검사하므로
 * Gradle isolated projects·configuration cache와 호환된다(다른 프로젝트 모델을 읽지 않는다).
 */
@CacheableTask
abstract class CheckModuleRulesTask : DefaultTask() {

    @get:Input
    abstract val modulePath: Property<String>

    @get:Input
    abstract val configurationName: Property<String>

    @get:Input
    abstract val rootComponent: Property<ResolvedComponentResult>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val self = modulePath.get()
        val root = rootComponent.get()
        val problems = mutableListOf<String>()

        // 1) 직접 프로젝트 의존 규칙
        val directProjects = root.dependencies
            .mapNotNull { (it.requested as? ProjectComponentSelector)?.projectPath }
            .filter { it != self }
            .toSortedSet()
        problems += ModuleRules.projectViolations(self, directProjects)

        // 2) 네트워크·수집 라이브러리. :core:download 를 거쳐 들어온 것은 그 모듈 규칙으로 검사한다.
        val isDownload = self == ModuleRules.DOWNLOAD
        val reached = linkedMapOf<String, String>() // group:name -> 처음 발견한 경로
        val seen = HashSet<Any>()
        fun walk(component: ResolvedComponentResult, trail: String) {
            if (!seen.add(component.id)) return
            for (dep in component.dependencies) {
                if (dep !is ResolvedDependencyResult) continue
                val selected = dep.selected
                when (val id = selected.id) {
                    is ProjectComponentIdentifier -> {
                        if (!isDownload && id.projectPath == ModuleRules.DOWNLOAD) continue
                        walk(selected, "$trail > ${id.projectPath}")
                    }
                    is ModuleComponentIdentifier -> {
                        val coordinate = "${id.group}:${id.module}"
                        reached.putIfAbsent(coordinate, "$trail > $coordinate:${id.version}")
                        walk(selected, "$trail > $coordinate")
                    }
                    else -> walk(selected, trail)
                }
            }
        }
        walk(root, self)
        problems += ModuleRules.libraryViolations(self, reached, configurationName.get())

        val text = buildString {
            appendLine("module=$self configuration=${configurationName.get()}")
            appendLine("direct project dependencies=${directProjects.joinToString()}")
            appendLine("external modules=${reached.size}")
            problems.forEach { appendLine("VIOLATION $it") }
        }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText(text)
        if (problems.isNotEmpty()) {
            throw GradleException("모듈 규칙 위반 (${problems.size}건)\n" + problems.joinToString("\n") { "  - $it" })
        }
    }
}

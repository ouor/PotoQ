package app.potoq.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.File
import java.util.jar.JarFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 네트워크 API 목록 (ARCHITECTURE 6장 바이트코드 검사). 내부 이름(`/` 구분).
 * Lint 규칙 `PotoqNetworkOutsideDownload`(:lint)와 같은 목록을 유지한다.
 */
internal object NetworkApis {
    val types = setOf(
        "java/net/Socket", "java/net/ServerSocket", "java/net/DatagramSocket", "java/net/MulticastSocket",
        "java/net/URLConnection", "java/net/HttpURLConnection", "java/net/JarURLConnection",
        "javax/net/SocketFactory", "javax/net/ssl/SSLSocketFactory", "javax/net/ssl/SSLSocket",
        "javax/net/ssl/HttpsURLConnection",
        "java/nio/channels/SocketChannel", "java/nio/channels/ServerSocketChannel",
        "java/nio/channels/DatagramChannel", "java/nio/channels/AsynchronousSocketChannel",
        "android/webkit/WebView",
    )
    val typePrefixes = listOf("java/net/http/", "android/net/http/")
    /** 타입 자체는 무해하지만 연결을 여는 메서드. */
    val methods = setOf("java/net/URL.openConnection", "java/net/URL.openStream", "java/net/URL.getContent")

    fun isNetworkType(internalName: String) =
        internalName in types || typePrefixes.any { internalName.startsWith(it) }

    /**
     * 존재 자체가 금지인 패키지(r4 11.1). ORT Java 바인딩(`ai.onnxruntime`)은 텔레메트리·초기화 provider 를 들고 온다:
     * 우리는 so·헤더만 쓰고 자체 JNI 로 부른다. 이 패키지의 클래스가 있거나 참조되면 디버그·릴리스 모두 실패.
     */
    val forbiddenPackages = listOf("ai/onnxruntime/")

    fun isForbidden(internalName: String) = forbiddenPackages.any { internalName.startsWith(it) }
}

/**
 * 변형의 **모든 클래스**(우리 모듈 + 외부 라이브러리, dex 직전)를 ASM으로 읽는다.
 * - [checkNetwork](릴리스): 네트워크 API를 참조하는 클래스가 허용 목록(`build-logic/network-allowlist.txt`) 밖이면 실패.
 * - 항상(디버그·릴리스): 금지 패키지([NetworkApis.forbiddenPackages]) 클래스가 있거나 참조되면 실패(r4).
 * 보고서에는 허용된 참조도 모두 남겨 리뷰에서 보이게 한다.
 */
@CacheableTask
abstract class VerifyNetworkIsolationTask : DefaultTask() {

    @get:Classpath
    abstract val allJars: ListProperty<RegularFile>

    @get:Classpath
    abstract val allDirectories: ListProperty<Directory>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    /** true = 네트워크 API·진단 코드 검사까지(release·benchmark). false = 금지 패키지만(디버그). */
    @get:Input
    abstract val checkNetwork: Property<Boolean>

    /**
     * R8 mapping.txt(축소 변형, M4). 있으면 허용 목록 밖의 네트워크 참조 클래스라도 **R8 뒤 남은 것이 하나도 없으면**
     * (클래스로도, 다른 클래스에 인라인·병합된 코드의 출처로도 mapping 에 없으면) 통과. 조금이라도 남으면 위반.
     */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mapping: RegularFileProperty

    @TaskAction
    fun verify() {
        val allowed = readList(allowlist.get().asFile).map { it.replace('.', '/') }
        val hits = sortedMapOf<String, MutableSet<String>>() // class -> referenced APIs
        val forbidden = sortedMapOf<String, MutableSet<String>>() // class -> forbidden refs (or itself)
        val debugOnly = sortedMapOf<String, MutableSet<String>>() // class -> 진단 코드 사유(release·benchmark 만 판정)

        fun scan(bytes: ByteArray) {
            val c = scanClass(bytes)
            if (c.networkRefs.isNotEmpty()) hits.getOrPut(c.className) { sortedSetOf() } += c.networkRefs
            if (c.forbiddenRefs.isNotEmpty()) forbidden.getOrPut(c.className) { sortedSetOf() } += c.forbiddenRefs
            if (c.debugOnly.isNotEmpty()) debugOnly.getOrPut(c.className) { sortedSetOf() } += c.debugOnly
        }
        allJars.get().forEach { jar ->
            JarFile(jar.asFile).use { zip ->
                zip.entries().asSequence()
                    .filter { it.name.endsWith(".class") && !it.name.startsWith("META-INF/") }
                    .forEach { scan(zip.getInputStream(it).readBytes()) }
            }
        }
        allDirectories.get().forEach { dir ->
            dir.asFile.walkTopDown().filter { it.isFile && it.name.endsWith(".class") }.forEach { scan(it.readBytes()) }
        }

        val survivors = mapping.orNull?.asFile?.let { f -> f.bufferedReader().useLines { survivingClasses(it) } }
        val outsideAllowlist = if (checkNetwork.get()) networkViolations(hits, allowed) else emptyMap()
        val violations = if (survivors == null) outsideAllowlist else outsideAllowlist.filterKeys { it in survivors }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText(buildString {
            appendLine("# 금지 패키지(${NetworkApis.forbiddenPackages.joinToString()}) 클래스·참조")
            forbidden.forEach { (cls, refs) -> appendLine("VIOLATION ${cls.replace('/', '.')} -> ${refs.joinToString()}") }
            if (checkNetwork.get()) {
                appendLine("# 진단 코드(ADR-0012, 디버그 전용)")
                debugOnly.forEach { (cls, why) -> appendLine("VIOLATION ${cls.replace('/', '.')} -> ${why.joinToString()}") }
                appendLine("# 네트워크 API를 참조하는 클래스 (허용 목록: build-logic/network-allowlist.txt)")
                if (survivors != null) appendLine("# removed-by-r8 = 허용 목록 밖이지만 R8 뒤 코드가 하나도 남지 않음(mapping.txt)")
                hits.forEach { (cls, apis) ->
                    val mark = when {
                        cls in violations -> "VIOLATION"
                        cls in outsideAllowlist -> "removed-by-r8"
                        else -> "allowed"
                    }
                    appendLine("$mark ${cls.replace('/', '.')} -> ${apis.joinToString()}")
                }
                survivors?.let { s ->
                    allowed.filter { p -> s.none { it.startsWith(p) } }
                        .forEach { appendLine("# 허용 목록 중 R8 뒤 남은 클래스가 없는 항목(정리 후보): ${it.replace('/', '.')}") }
                }
            }
        })
        if (forbidden.isNotEmpty()) {
            throw GradleException(
                "금지 패키지가 APK 에 들어갑니다(r4 11.1, ORT Java 바인딩 금지 — so·헤더만 자체 JNI 로).\n" +
                    forbidden.entries.take(20).joinToString("\n") { (cls, refs) -> "  - ${cls.replace('/', '.')} -> ${refs.joinToString()}" } +
                    "\n보고서: ${report.get().asFile}",
            )
        }
        if (checkNetwork.get() && debugOnly.isNotEmpty()) {
            throw GradleException(
                "진단 코드가 디버그 아닌 빌드에 들어갑니다(ADR-0012): src/debug 로 옮기거나 PotoqLog 를 쓰세요.\n" +
                    debugOnly.entries.take(20).joinToString("\n") { (cls, why) -> "  - ${cls.replace('/', '.')} -> ${why.joinToString()}" } +
                    "\n보고서: ${report.get().asFile}",
            )
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "네트워크 격리 위반: :core:download 밖에서 네트워크 API를 참조합니다 (ADR-0007).\n" +
                    violations.entries.joinToString("\n") { (cls, apis) ->
                        "  - ${cls.replace('/', '.')} -> ${apis.joinToString()}"
                    } +
                    "\n외부 라이브러리라면 허용 목록 추가는 아키텍트 리뷰가 필요합니다. 보고서: ${report.get().asFile}",
            )
        }
    }
}

/** 클래스 한 개의 검사 결과. 이름은 내부 이름(`/`), 참조는 `.` 이름. */
internal data class ClassScan(
    val className: String,
    val networkRefs: Set<String>,
    val forbiddenRefs: Set<String>,
    /** 디버그 전용이어야 하는 것(ADR-0012): 진단 클래스 자체, DiagCommand·DiagStateSection 구현, 우리 코드의 android.util.Log. */
    val debugOnly: Set<String> = emptySet(),
)

/**
 * 진단 코드 판정(ADR-0012 5, ARCHITECTURE 13.5). release·benchmark 에 있으면 실패.
 * 포트(`app/potoq/core/common/diag/`: UsageLog·DiagCommand 인터페이스 등)는 예외.
 */
internal object DiagRules {
    private const val OURS = "app/potoq/"
    private const val PORTS = "app/potoq/core/common/diag/"
    val implementedPorts = setOf("app/potoq/core/common/diag/DiagCommand", "app/potoq/core/common/diag/DiagStateSection")
    const val LOG = "android/util/Log"

    fun isOurs(cls: String) = cls.startsWith(OURS)

    fun isDiagClass(cls: String) = isOurs(cls) && !cls.startsWith(PORTS) && ("/debug/" in cls || "/diag/" in cls)
}

/** 클래스 바이트를 읽어 네트워크 API 참조와 금지 패키지 참조(또는 클래스 자체)를 모은다. */
internal fun scanClass(bytes: ByteArray): ClassScan {
    val collector = ReferenceCollector()
    ClassReader(bytes).accept(collector, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    val forbidden = sortedSetOf<String>().apply {
        if (NetworkApis.isForbidden(collector.className)) add("(class itself)")
        addAll(collector.forbiddenRefs)
    }
    val cls = collector.className
    val debugOnly = sortedSetOf<String>().apply {
        if (DiagRules.isDiagClass(cls)) add("(debug/diag class)")
        if (DiagRules.isOurs(cls)) {
            collector.interfaces.filter { it in DiagRules.implementedPorts }.forEach { add("implements ${it.replace('/', '.')}") }
            if (collector.usesLog) add("android.util.Log")
        }
    }
    return ClassScan(cls, collector.found, forbidden, debugOnly)
}

/**
 * R8 mapping.txt 에 이름이 나오는 원래 클래스(내부 이름 `/`): 남은 클래스 줄(`원래 -> 바뀐:`)과,
 * 멤버 줄에 한정 이름으로 적힌 출처(다른 클래스에 인라인·병합된 메서드 `a.B.m(`, 옮겨진 필드 `T a.B.f ->`).
 * 여기 없는 클래스는 R8 뒤 코드가 하나도 남지 않은 것이다.
 */
internal fun survivingClasses(lines: Sequence<String>): Set<String> {
    val out = HashSet<String>()
    val qualifiedMethod = Regex("""([\w$]+(?:\.[\w$]+)+)\.[\w$<>-]+\(""")
    val qualifiedField = Regex("""^\s+\S+ ([\w$]+(?:\.[\w$]+)+)\.[\w$]+ -> """)
    lines.forEach { line ->
        if (line.isEmpty() || line.trimStart().startsWith("#")) return@forEach
        if (!line[0].isWhitespace()) {
            val arrow = line.indexOf(" -> ")
            if (arrow > 0) out += line.substring(0, arrow).trim().replace('.', '/')
            return@forEach
        }
        val sig = line.substringBefore(" -> ")
        qualifiedMethod.find(sig)?.let { out += it.groupValues[1].replace('.', '/') }
        qualifiedField.find(line)?.let { out += it.groupValues[1].replace('.', '/') }
    }
    return out
}

/** 허용 목록(내부 이름 접두어) 밖에서 네트워크 API 를 참조하는 클래스. */
internal fun networkViolations(hits: Map<String, Set<String>>, allowedPrefixes: List<String>): Map<String, Set<String>> =
    hits.filterKeys { cls -> allowedPrefixes.none { cls.startsWith(it) } }

private class ReferenceCollector : ClassVisitor(Opcodes.ASM9) {
    var className = ""
    val found = sortedSetOf<String>()
    val forbiddenRefs = sortedSetOf<String>()
    var interfaces: List<String> = emptyList()
    var usesLog = false

    private fun type(internalName: String?) {
        if (internalName == null) return
        val element = if (internalName.startsWith("[")) Type.getType(internalName).elementType.internalName else internalName
        if (NetworkApis.isNetworkType(element)) found += element.replace('/', '.')
        if (NetworkApis.isForbidden(element)) forbiddenRefs += element.replace('/', '.')
    }

    private fun descriptor(desc: String?) {
        if (desc == null) return
        val t = Type.getType(desc)
        val types = if (t.sort == Type.METHOD) t.argumentTypes.toList() + t.returnType else listOf(t)
        types.filter { it.sort == Type.OBJECT || it.sort == Type.ARRAY }.forEach { type(it.internalName) }
    }

    override fun visit(v: Int, access: Int, name: String, sig: String?, superName: String?, interfaces: Array<out String>?) {
        className = name
        type(superName)
        this.interfaces = interfaces?.toList().orEmpty()
        interfaces?.forEach(::type)
    }

    override fun visitField(access: Int, name: String?, desc: String?, sig: String?, value: Any?): FieldVisitor? {
        descriptor(desc)
        return null
    }

    override fun visitMethod(access: Int, name: String?, desc: String?, sig: String?, ex: Array<out String>?): MethodVisitor {
        descriptor(desc)
        return object : MethodVisitor(Opcodes.ASM9) {
            override fun visitMethodInsn(op: Int, owner: String, name: String, desc: String, itf: Boolean) {
                type(owner)
                if (owner == DiagRules.LOG) usesLog = true
                if ("$owner.$name" in NetworkApis.methods) found += "${owner.replace('/', '.')}.$name"
            }
            override fun visitFieldInsn(op: Int, owner: String, name: String, desc: String) = type(owner)
            override fun visitTypeInsn(op: Int, type: String) = type(type)
            override fun visitLdcInsn(value: Any?) {
                if (value is Type && (value.sort == Type.OBJECT || value.sort == Type.ARRAY)) type(value.internalName)
            }
            override fun visitInvokeDynamicInsn(name: String?, desc: String?, bsm: Handle?, vararg args: Any?) {
                args.forEach { if (it is Handle) { type(it.owner); if ("${it.owner}.${it.name}" in NetworkApis.methods) found += "${it.owner.replace('/', '.')}.${it.name}" } }
            }
        }
    }
}

/**
 * 병합 매니페스트 검사(ARCHITECTURE 6장): 권한이 허용 목록(`build-logic/permissions-allowlist.txt`)보다 늘면 실패,
 * `uses-native-library libcdsprpc.so` 존재(2.1), `allowBackup=false`(백업 비활성).
 * r4: 구성요소(activity·activity-alias·service·receiver·provider)가 `build-logic/components-allowlist.txt` 밖이면 실패
 * (`debug:` 접두어 항목은 디버그 변형에서만 허용), 릴리스는 cleartext(`usesCleartextTraffic=true`)·`networkSecurityConfig` 금지.
 */
@CacheableTask
abstract class VerifyManifestTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val componentsAllowlist: RegularFileProperty

    @get:Input
    abstract val release: Property<Boolean>

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val allowed = readList(allowlist.get().asFile).map { it.replace("\${applicationId}", applicationId.get()) }.toSet()
        val entries = readList(componentsAllowlist.get().asFile).map { it.replace("\${applicationId}", applicationId.get()) }
        val (permissions, components, problems) = checkManifest(mergedManifest.get().asFile, allowed, entries, release.get())

        report.get().asFile.apply { parentFile.mkdirs() }.writeText(
            permissions.joinToString("\n", postfix = "\n") +
                components.joinToString("\n", postfix = "\n") +
                problems.joinToString("\n") { "VIOLATION $it" },
        )
        if (problems.isNotEmpty()) {
            throw GradleException("매니페스트 검사 실패\n" + problems.joinToString("\n") { "  - $it" })
        }
    }
}

/** [checkManifest] 결과. */
internal data class ManifestCheck(val permissions: Set<String>, val components: Set<String>, val problems: List<String>)

/**
 * 병합 매니페스트 판정(순수 함수, 테스트 대상). [allowedPermissions]·[componentEntries] 는 `${applicationId}` 를 바꾼 목록.
 * [componentEntries] 의 `debug:` 항목은 [release] 가 아닐 때만 허용.
 */
internal fun checkManifest(manifest: java.io.File, allowedPermissions: Set<String>, componentEntries: List<String>, release: Boolean): ManifestCheck {
    val androidNs = "http://schemas.android.com/apk/res/android"
    val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(manifest)
    fun names(tag: String) = doc.getElementsByTagName(tag).let { list ->
        (0 until list.length).map { list.item(it).attributes.getNamedItemNS(androidNs, "name").nodeValue }
    }
    val permissions = (names("uses-permission") + names("uses-permission-sdk-23")).toSortedSet()
    val problems = mutableListOf<String>()
    permissions.filterNot { it in allowedPermissions }.forEach {
        problems += "허용 목록에 없는 권한: $it (추가는 아키텍트 리뷰 후 build-logic/permissions-allowlist.txt)"
    }
    if ("libcdsprpc.so" !in names("uses-native-library")) {
        problems += "<uses-native-library android:name=\"libcdsprpc.so\" android:required=\"false\"/> 선언이 없습니다(ARCHITECTURE 2.1)."
    }
    val application = doc.getElementsByTagName("application").item(0)
    fun appAttr(name: String) = application?.attributes?.getNamedItemNS(androidNs, name)?.nodeValue
    if (appAttr("allowBackup") != "false") problems += "android:allowBackup=\"false\" 가 아닙니다(ARCHITECTURE 6장 백업)."

    // r4: 구성요소 허용 목록.
    val componentTags = listOf("activity", "activity-alias", "service", "receiver", "provider")
    val components = componentTags.flatMap { tag -> names(tag).map { "$tag $it" } }.toSortedSet()
    val allowedComponents = componentEntries.mapNotNull { e ->
        when {
            e.startsWith("debug:") -> if (release) null else e.removePrefix("debug:").trim()
            else -> e
        }
    }.toSet()
    components.filterNot { it in allowedComponents }.forEach {
        problems += "허용 목록에 없는 구성요소: $it (추가는 아키텍트 리뷰 후 build-logic/components-allowlist.txt)"
    }

    // r4: 릴리스 평문 금지.
    if (release) {
        if (appAttr("usesCleartextTraffic") == "true") problems += "릴리스에 android:usesCleartextTraffic=\"true\" 가 있습니다(r4)."
        appAttr("networkSecurityConfig")?.let { problems += "릴리스에 android:networkSecurityConfig=\"$it\" 가 있습니다(r4, 디버그 소스셋에만 둔다)." }
    }
    return ManifestCheck(permissions, components, problems)
}

/** `#` 주석과 빈 줄을 뺀 줄 목록. 줄 끝 주석(`값  # 이유`)도 허용. */
internal fun readList(file: File): List<String> =
    file.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

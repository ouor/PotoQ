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
}

/**
 * 릴리스 변형의 **모든 클래스**(우리 모듈 + 외부 라이브러리, dex 직전)를 ASM으로 읽어 네트워크 API를 참조하는
 * 클래스를 찾는다. 허용 목록(`build-logic/network-allowlist.txt`, 패키지/클래스 접두어) 밖이면 실패.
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

    @TaskAction
    fun verify() {
        val allowed = readList(allowlist.get().asFile).map { it.replace('.', '/') }
        val hits = sortedMapOf<String, MutableSet<String>>() // class -> referenced APIs

        fun scan(bytes: ByteArray) {
            val collector = ReferenceCollector()
            ClassReader(bytes).accept(collector, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            if (collector.found.isNotEmpty()) hits.getOrPut(collector.className) { sortedSetOf() } += collector.found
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

        val violations = hits.filterKeys { cls -> allowed.none { cls.startsWith(it) } }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText(buildString {
            appendLine("# 네트워크 API를 참조하는 클래스 (허용 목록: build-logic/network-allowlist.txt)")
            hits.forEach { (cls, apis) ->
                val mark = if (cls in violations) "VIOLATION" else "allowed"
                appendLine("$mark ${cls.replace('/', '.')} -> ${apis.joinToString()}")
            }
        })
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

    private class ReferenceCollector : ClassVisitor(Opcodes.ASM9) {
        var className = ""
        val found = sortedSetOf<String>()

        private fun type(internalName: String?) {
            if (internalName == null) return
            val element = if (internalName.startsWith("[")) Type.getType(internalName).elementType.internalName else internalName
            if (NetworkApis.isNetworkType(element)) found += element.replace('/', '.')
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
}

/**
 * 병합 매니페스트 검사(ARCHITECTURE 6장): 권한이 허용 목록(`build-logic/permissions-allowlist.txt`)보다 늘면 실패,
 * `uses-native-library libcdsprpc.so` 존재(2.1), `allowBackup=false`(백업 비활성).
 */
@CacheableTask
abstract class VerifyManifestTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val androidNs = "http://schemas.android.com/apk/res/android"
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(mergedManifest.get().asFile)
        fun names(tag: String) = doc.getElementsByTagName(tag).let { list ->
            (0 until list.length).map { list.item(it).attributes.getNamedItemNS(androidNs, "name").nodeValue }
        }
        val permissions = (names("uses-permission") + names("uses-permission-sdk-23")).toSortedSet()
        val allowed = readList(allowlist.get().asFile).map { it.replace("\${applicationId}", applicationId.get()) }.toSet()
        val problems = mutableListOf<String>()
        permissions.filterNot { it in allowed }.forEach {
            problems += "허용 목록에 없는 권한: $it (추가는 아키텍트 리뷰 후 build-logic/permissions-allowlist.txt)"
        }
        if ("libcdsprpc.so" !in names("uses-native-library")) {
            problems += "<uses-native-library android:name=\"libcdsprpc.so\" android:required=\"false\"/> 선언이 없습니다(ARCHITECTURE 2.1)."
        }
        val application = doc.getElementsByTagName("application").item(0)
        val allowBackup = application?.attributes?.getNamedItemNS(androidNs, "allowBackup")?.nodeValue
        if (allowBackup != "false") problems += "android:allowBackup=\"false\" 가 아닙니다(ARCHITECTURE 6장 백업)."

        report.get().asFile.apply { parentFile.mkdirs() }.writeText(
            permissions.joinToString("\n", postfix = "\n") + problems.joinToString("\n") { "VIOLATION $it" },
        )
        if (problems.isNotEmpty()) {
            throw GradleException("매니페스트 검사 실패\n" + problems.joinToString("\n") { "  - $it" })
        }
    }
}

/** `#` 주석과 빈 줄을 뺀 줄 목록. 줄 끝 주석(`값  # 이유`)도 허용. */
internal fun readList(file: File): List<String> =
    file.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

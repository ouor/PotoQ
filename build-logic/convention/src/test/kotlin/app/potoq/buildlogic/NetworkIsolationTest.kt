package app.potoq.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes

/** 바이트코드 검사 판정(ARCHITECTURE 6장, r4 11.1). ASM 으로 만든 클래스를 실제 스캐너에 넣는다. */
class NetworkIsolationTest {
    private fun classBytes(name: String, body: (ClassWriter) -> Unit = {}): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null)
        body(cw)
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun method(cw: ClassWriter, insns: (org.objectweb.asm.MethodVisitor) -> Unit) {
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "f", "()V", null, null)
        mv.visitCode()
        insns(mv)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
    }

    @Test
    fun urlOpenConnectionIsFound() {
        val bytes = classBytes("app/potoq/feature/Leak") { cw ->
            method(cw) { mv ->
                mv.visitInsn(Opcodes.ACONST_NULL)
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/net/URL", "openConnection", "()Ljava/net/URLConnection;", false)
                mv.visitInsn(Opcodes.POP)
            }
        }
        val scan = scanClass(bytes)
        assertEquals("app/potoq/feature/Leak", scan.className)
        assertTrue(scan.networkRefs.toString(), "java.net.URL.openConnection" in scan.networkRefs)
    }

    @Test
    fun socketFieldAndSubclassAreFound() {
        val field = scanClass(classBytes("a/Holder") { it.visitField(Opcodes.ACC_PRIVATE, "s", "Ljava/net/Socket;", null, null).visitEnd() })
        assertEquals(setOf("java.net.Socket"), field.networkRefs)
        val cw = ClassWriter(0).apply {
            visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "a/MyWebView", null, "android/webkit/WebView", null)
            visitEnd()
        }
        assertEquals(setOf("android.webkit.WebView"), scanClass(cw.toByteArray()).networkRefs)
    }

    @Test
    fun plainUrlUseWithoutConnectionIsFine() {
        val bytes = classBytes("a/Parse") { cw ->
            method(cw) { mv ->
                mv.visitInsn(Opcodes.ACONST_NULL)
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/net/URL", "getHost", "()Ljava/lang/String;", false)
                mv.visitInsn(Opcodes.POP)
            }
        }
        assertEquals(emptySet<String>(), scanClass(bytes).networkRefs)
    }

    @Test
    fun onnxRuntimeJavaClassesAreForbidden() {
        assertEquals(setOf("(class itself)"), scanClass(classBytes("ai/onnxruntime/OrtEnvironment")).forbiddenRefs)
        val user = classBytes("app/potoq/core/ml/Uses") { it.visitField(Opcodes.ACC_PRIVATE, "e", "Lai/onnxruntime/OrtSession;", null, null).visitEnd() }
        assertEquals(setOf("ai.onnxruntime.OrtSession"), scanClass(user).forbiddenRefs)
    }

    @Test
    fun allowlistMatchesByPrefixOnly() {
        val hits = mapOf(
            "app/potoq/core/download/engine/FileFetcher" to setOf("java.net.Socket"),
            "app/potoq/core/media/Leak" to setOf("java.net.Socket"),
            "androidx/media3/datasource/HttpEngineDataSource\$Factory" to setOf("android.net.http.HttpEngine"),
        )
        val allowed = listOf("app.potoq.core.download.", "androidx.media3.datasource.HttpEngineDataSource").map { it.replace('.', '/') }
        assertEquals(setOf("app/potoq/core/media/Leak"), networkViolations(hits, allowed).keys)
    }
}

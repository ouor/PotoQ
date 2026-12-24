package app.potoq.core.ml.runtime

import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ORT 오류(ORT C API 의 OrtErrorCode 와 메시지). */
class OrtNativeException(val code: Int, message: String) : RuntimeException(message)

/** ONNX 텐서 원소 형식(ONNXTensorElementDataType 값). */
enum class TensorType(val onnx: Int, val bytes: Int) {
    FLOAT(1, 4), UINT8(2, 1), INT8(3, 1), UINT16(4, 2), INT32(6, 4),
}

/** 입력 하나: direct ByteBuffer(little-endian) + 모양. 복사 없이 텐서로 감싼다. */
class TensorInput(val buffer: ByteBuffer, val type: TensorType, val shape: LongArray) {
    init {
        require(buffer.isDirect) { "direct buffer required" }
        require(buffer.capacity().toLong() == shape.fold(1L, Long::times) * type.bytes) { "size mismatch" }
    }

    companion object {
        fun allocate(type: TensorType, vararg shape: Long): TensorInput =
            TensorInput(directBuffer((shape.fold(1L, Long::times) * type.bytes).toInt()), type, shape)
    }
}

fun directBuffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN)

/** 세션 생성 인자. [ep] = "QNN" 또는 "CPU". */
data class NativeSessionConfig(
    val ep: String,
    val epOptions: Map<String, String> = emptyMap(),
    val sessionConfig: Map<String, String> = emptyMap(),
    val symbolicDims: Map<String, Long> = emptyMap(),
    val threads: Int = 4,
)

/** ORT 세션 하나(스레드 안전하지 않게 쓴다: 호출은 [ModelRuntime] 의 전용 스레드에서만). */
class NativeSession private constructor(private var handle: Long) : Closeable {
    val inputNames: List<String> = OrtNative.nativeInputNames(handle).toList()

    /** 실행하고 0번 출력을 [out] 에 쓴다. 반환: 출력 바이트 수. */
    fun run(inputs: List<TensorInput>, out: ByteBuffer, runConfig: Map<String, String> = emptyMap()): Int {
        check(handle != 0L) { "closed" }
        val n = OrtNative.nativeRun(
            handle,
            inputs.map { it.buffer }.toTypedArray(),
            inputs.map { it.type.onnx }.toIntArray(),
            inputs.map { it.shape }.toTypedArray(),
            out,
            runConfig.keys.toTypedArray(),
            runConfig.values.toTypedArray(),
        )
        check(n >= 0) { "output buffer too small: need ${-n} bytes" }
        out.position(0).limit(n.toInt())
        return n.toInt()
    }

    override fun close() {
        if (handle != 0L) {
            OrtNative.nativeClose(handle)
            handle = 0L
        }
    }

    companion object {
        fun open(modelPath: String, config: NativeSessionConfig): NativeSession {
            OrtNative.ensureLoaded()
            val h = OrtNative.nativeCreate(
                modelPath, config.ep,
                config.epOptions.keys.toTypedArray(), config.epOptions.values.toTypedArray(),
                config.sessionConfig.keys.toTypedArray(), config.sessionConfig.values.toTypedArray(),
                config.symbolicDims.keys.toTypedArray(), config.symbolicDims.values.toLongArray(),
                config.threads,
            )
            return NativeSession(h)
        }
    }
}

internal object OrtNative {
    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (!loaded) {
            System.loadLibrary("onnxruntime")
            System.loadLibrary("potoq_ort")
            loaded = true
        }
    }

    @JvmStatic external fun nativeCreate(
        path: String, ep: String, epKeys: Array<String>, epValues: Array<String>,
        cfgKeys: Array<String>, cfgValues: Array<String>, dimNames: Array<String>, dimValues: LongArray, threads: Int,
    ): Long

    @JvmStatic external fun nativeInputNames(handle: Long): Array<String>

    @JvmStatic external fun nativeRun(
        handle: Long, inputs: Array<ByteBuffer>, types: IntArray, shapes: Array<LongArray>, out: ByteBuffer,
        runKeys: Array<String>, runValues: Array<String>,
    ): Long

    @JvmStatic external fun nativeClose(handle: Long)
}

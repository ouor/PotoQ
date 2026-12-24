package app.potoq.core.ml.siglip

import android.graphics.Bitmap
import app.potoq.core.ml.runtime.OpenedSession
import app.potoq.core.ml.runtime.TensorInput
import app.potoq.core.ml.runtime.TensorType
import app.potoq.core.ml.runtime.directBuffer
import app.potoq.core.model.ComputeBackend

/**
 * SigLIP2 이미지 인코더. 입력 = 정확히 224×224 비트맵(MediaDecoder embed 규칙), 출력 = L2 정규화 768차원.
 * 입력 텐서: RGB 평면 uint16 = 바이트 값 × 257(tools/model-bundle prep.image_u16 과 같음).
 * 스레드 안전하지 않다: [app.potoq.core.ml.runtime.ModelRuntime] 의 NPU 스레드에서만 부른다.
 */
class ImageEncoder internal constructor(private val session: OpenedSession) : AutoCloseable {
    val backend: ComputeBackend get() = session.backend

    private val input = TensorInput.allocate(TensorType.UINT16, 1, 3, SIZE.toLong(), SIZE.toLong())
    private val out = directBuffer(SiglipSpec.DIM * 2)
    private val px = IntArray(SIZE * SIZE)
    private val planes = ShortArray(3 * SIZE * SIZE)

    fun embed(bitmap: Bitmap, runConfig: Map<String, String> = emptyMap()): FloatArray {
        require(bitmap.width == SIZE && bitmap.height == SIZE) { "need ${SIZE}x$SIZE, got ${bitmap.width}x${bitmap.height}" }
        bitmap.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val plane = SIZE * SIZE
        val dst = planes
        for (i in 0 until plane) {
            val p = px[i]
            dst[i] = (((p shr 16) and 0xFF) * 257).toShort()
            dst[plane + i] = (((p shr 8) and 0xFF) * 257).toShort()
            dst[2 * plane + i] = ((p and 0xFF) * 257).toShort()
        }
        input.buffer.asShortBuffer().put(dst) // 한 번에 복사(원소별 put 은 느리다)
        session.session.run(listOf(input), out, runConfig)
        return SiglipSpec.IMAGE_OUT.dequantizeNormalized(out.asShortBuffer())
    }

    override fun close() = session.close()

    companion object {
        const val SIZE = SiglipSpec.IMAGE_SIZE
    }
}

package app.potoq.core.ml.tokenizer

import java.io.Closeable
import java.io.File

/**
 * SigLIP2 토크나이저(ADR-0003). HF `tokenizers`(Rust) JNI `libpotoq_tok.so` + 묶음의 tokenizer.json.
 * 규칙은 네이티브 코드에 고정: 소문자화 → `<eos>`(1) → 64 고정(초과 시 63 + `<eos>`), `<pad>`=0 오른쪽.
 *
 * 로드 0.9 s(34 MB JSON) → 모델 준비 직후·유휴 시 백그라운드에서 연다. [encode] 는 15 µs 수준, 스레드 안전.
 */
class SiglipTokenizer private constructor(private var handle: Long) : Closeable {

    /** 결과: id 64개와 패딩이 아닌 길이. */
    class Tokens(val ids: IntArray, val length: Int)

    fun encode(text: String): Tokens {
        val ids = IntArray(MAX_TOKENS)
        val h = handle
        check(h != 0L) { "closed" }
        val n = NativeTokenizer.nativeEncode(h, text, ids)
        return Tokens(ids, n)
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            NativeTokenizer.nativeFree(handle)
            handle = 0L
        }
    }

    companion object {
        const val MAX_TOKENS = 64

        fun load(tokenizerJson: File): SiglipTokenizer {
            NativeTokenizer.ensureLoaded()
            return SiglipTokenizer(NativeTokenizer.nativeLoad(tokenizerJson.absolutePath))
        }
    }
}

internal object NativeTokenizer {
    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (!loaded) {
            System.loadLibrary("potoq_tok")
            loaded = true
        }
    }

    @JvmStatic external fun nativeLoad(path: String): Long
    @JvmStatic external fun nativeEncode(handle: Long, text: String, out: IntArray): Int
    @JvmStatic external fun nativeFree(handle: Long)
}

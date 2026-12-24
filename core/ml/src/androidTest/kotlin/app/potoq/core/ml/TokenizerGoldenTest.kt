package app.potoq.core.ml

import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.ml.tokenizer.SiglipTokenizer
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/**
 * ADR-0003 병합 조건: 골든 1,558개(PC transformers) 100% 일치.
 * 골든 재생성: tools/model-bundle/gen_golden.py → core/ml/src/androidTest/assets/tokenizer-golden/.
 */
class TokenizerGoldenTest {
    private fun asset(name: String): List<String> =
        InstrumentationRegistry.getInstrumentation().context.assets.open("tokenizer-golden/$name")
            .bufferedReader(Charsets.UTF_8).readText().split("\n").dropLastWhile { it.isEmpty() }

    @Test
    fun goldenSetMatches100Percent() {
        val root = TestBundle.requireBundle()
        val queries = asset("queries.txt")
        val golden = asset("golden_ids.txt")
        assertThat(queries.size).isEqualTo(golden.size)
        val t0 = System.nanoTime()
        val tok = SiglipTokenizer.load(File(root, "siglip2/tokenizer.json"))
        measure("tokenizer.loadMs", (System.nanoTime() - t0) / 1_000_000)
        tok.use {
            val mismatches = ArrayList<Int>()
            val t1 = System.nanoTime()
            queries.forEachIndexed { i, q ->
                val ids = it.encode(q).ids.joinToString(" ")
                if (ids != golden[i]) mismatches += i
            }
            val us = (System.nanoTime() - t1) / 1000 / queries.size
            measure("tokenizer.encodeUsPerQuery", us)
            measure("tokenizer.match", "${queries.size - mismatches.size}/${queries.size}")
            assertThat(mismatches.take(10).map { queries[it] }).isEmpty()
        }
    }
}

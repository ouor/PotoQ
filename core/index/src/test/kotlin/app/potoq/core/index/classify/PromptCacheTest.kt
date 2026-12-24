package app.potoq.core.index.classify

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import org.junit.Test

class PromptCacheTest {
    private val v = Prompts.ALL.mapIndexed { i, p -> p to FloatArray(8) { (i * 8 + it).toFloat() } }.toMap()

    @Test fun roundTripAndKeyCheck() {
        val dir = Files.createTempDirectory("pv").toFile()
        val f = File(dir, PromptBank.FILE_NAME)
        PromptBank.write(f, "bundle-a|1", v)
        val back = PromptBank.read(f, "bundle-a|1")!!
        assertThat(back.keys).isEqualTo(v.keys)
        assertThat(back.getValue(Prompts.ALL.last()).toList()).isEqualTo(v.getValue(Prompts.ALL.last()).toList())
        assertThat(PromptBank.read(f, "bundle-b|1")).isNull()
        f.writeBytes(f.readBytes().copyOf(20))
        assertThat(PromptBank.read(f, "bundle-a|1")).isNull()
        assertThat(PromptBank.read(File(dir, "missing"), "bundle-a|1")).isNull()
        dir.deleteRecursively()
    }

    @Test fun differentPromptListIsRejected() {
        val dir = Files.createTempDirectory("pv").toFile()
        val f = File(dir, PromptBank.FILE_NAME)
        PromptBank.write(f, "k", v - Prompts.ALL.first())
        assertThat(PromptBank.read(f, "k")).isNull()
        dir.deleteRecursively()
    }
}

package app.potoq.core.media.share

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

class JpegPdfWriterTest {

    private fun jpeg(w: Int, h: Int): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, (x * 255 / w shl 16) or (y * 255 / h shl 8) or 0x40)
        return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    private fun write(pages: List<Pair<Int, Int>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        JpegPdfWriter(bytes, 595, 842, 24f).use { pdf -> pages.forEach { (w, h) -> pdf.addPage(jpeg(w, h), w, h) } }
        return bytes.toByteArray()
    }

    @Test fun xrefOffsetsPointAtObjects() {
        val pdf = write(listOf(400 to 300, 300 to 400, 50 to 50))
        val text = String(pdf, Charsets.ISO_8859_1)
        assertThat(text).startsWith("%PDF-1.4")
        assertThat(text).endsWith("%%EOF\n")
        val startxref = text.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        assertThat(text.substring(startxref)).startsWith("xref\n0 12\n")
        val entries = text.substring(startxref).lines().drop(3).take(11)
        entries.forEachIndexed { i, line ->
            val offset = line.substring(0, 10).toInt()
            assertThat(text.substring(offset)).startsWith("${i + 1} 0 obj\n")
        }
        assertThat(text).contains("/Type /Pages /Count 3 /Kids [5 0 R 8 0 R 11 0 R]")
    }

    @Test fun imageIsCenteredInsideMargins() {
        val text = String(write(listOf(1000 to 500)), Charsets.ISO_8859_1)
        // 상자 547×794, 가로 사진 → 폭 547, 높이 273.5, 세로 가운데
        assertThat(text).contains("q 547.00 0 0 273.50 24.00 284.25 cm /Im0 Do Q")
    }

    @Test fun emptyDocumentIsStillValid() {
        val text = String(write(emptyList()), Charsets.ISO_8859_1)
        assertThat(text).contains("/Type /Pages /Count 0 /Kids []")
    }

    /** 사람 확인용: build/pdf-check.pdf 를 남긴다(pymupdf 등으로 열어 볼 수 있다). */
    @Test fun writesSampleFile() {
        val f = File("build/pdf-check.pdf")
        f.parentFile.mkdirs()
        f.writeBytes(write(listOf(1200 to 900, 900 to 1200)))
        assertThat(f.length()).isGreaterThan(1000L)
    }
}

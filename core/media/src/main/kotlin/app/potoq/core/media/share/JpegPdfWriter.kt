package app.potoq.core.media.share

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.OutputStream
import java.util.Locale

/**
 * JPEG 장을 한 페이지씩 바로 파일에 쓰는 최소 PDF 1.4 작성기(순수 JVM). JPEG 바이트를 `/DCTDecode` 이미지로 그대로
 * 넣으므로 다시 압축하지 않고, 페이지를 쓰면 메모리에 남는 것은 오프셋 몇 개뿐이다.
 * (`android.graphics.pdf.PdfDocument` 는 모든 페이지의 비트맵을 `writeTo()` 까지 붙잡아 큰 바구니에서 메모리가 넘친다.)
 *
 * 구조: 1 = Catalog, 2 = Pages, 페이지마다 (이미지, 내용, 페이지) 객체 3개. [close] 에서 Pages·xref·trailer 를 쓴다.
 */
class JpegPdfWriter(out: OutputStream, private val pageW: Int, private val pageH: Int, private val margin: Float) : Closeable {
    private val out = CountingStream(BufferedOutputStream(out, 64 * 1024))
    private val offsets = ArrayList<Long>() // 객체 번호 n 의 오프셋 = offsets[n - 1]
    private val pageIds = ArrayList<Int>()
    private var closed = false

    init {
        write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        // 1, 2 번은 자리만 잡아 두고 close 에서 쓴다(Pages 의 Kids 를 끝에 알 수 있으므로).
        offsets += -1L
        offsets += -1L
    }

    /** [jpeg] 한 장을 가운데 맞춰 한 페이지로. [width]·[height] 는 JPEG 픽셀 크기. */
    fun addPage(jpeg: ByteArray, width: Int, height: Int) {
        check(!closed)
        require(width > 0 && height > 0)
        val imageId = nextId()
        beginObject(imageId)
        write("<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB")
        write(" /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
        out.write(jpeg)
        write("\nendstream\nendobj\n")

        val boxW = pageW - 2 * margin
        val boxH = pageH - 2 * margin
        val scale = minOf(boxW / width, boxH / height)
        val w = width * scale
        val h = height * scale
        val x = margin + (boxW - w) / 2
        val y = margin + (boxH - h) / 2
        val content = "q ${f(w)} 0 0 ${f(h)} ${f(x)} ${f(y)} cm /Im0 Do Q\n".toByteArray(Charsets.US_ASCII)
        val contentId = nextId()
        beginObject(contentId)
        write("<< /Length ${content.size} >>\nstream\n")
        out.write(content)
        write("endstream\nendobj\n")

        val pageId = nextId()
        beginObject(pageId)
        write("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageW $pageH] /Resources << /XObject << /Im0 $imageId 0 R >> >>")
        write(" /Contents $contentId 0 R >>\nendobj\n")
        pageIds += pageId
        out.flush()
    }

    val pageCount: Int get() = pageIds.size

    override fun close() {
        if (closed) return
        closed = true
        beginObject(1)
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        beginObject(2)
        write("<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>\nendobj\n")
        val xref = out.count
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) write(String.format(Locale.ROOT, "%010d 00000 n \n", o))
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.close()
    }

    private fun nextId(): Int {
        offsets += -1L
        return offsets.size
    }

    private fun beginObject(id: Int) {
        offsets[id - 1] = out.count
        write("$id 0 obj\n")
    }

    private fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private fun f(v: Float) = String.format(Locale.ROOT, "%.2f", v)

    private class CountingStream(private val inner: OutputStream) : OutputStream() {
        var count = 0L
            private set
        override fun write(b: Int) { inner.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { inner.write(b, off, len); count += len }
        override fun flush() = inner.flush()
        override fun close() = inner.close()
    }
}

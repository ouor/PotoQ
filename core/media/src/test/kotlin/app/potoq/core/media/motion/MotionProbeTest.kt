package app.potoq.core.media.motion

import app.potoq.core.database.media.MotionCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 합성 파일로 세 형식(XMP MicroVideoOffset, 삼성 SEF, HEIC mpvd)과 일반 JPEG 를 확인. */
class MotionProbeTest {
    private val video = ByteArray(5_000) { (it % 251).toByte() }

    private fun probe(bytes: ByteArray): MotionRange? {
        val f = File.createTempFile("motion", ".bin").apply { deleteOnExit(); writeBytes(bytes) }
        return RandomAccessFile(f, "r").use { MotionProbe.probe(it.channel) }
    }

    private fun jpeg(xmp: String? = null): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (xmp != null) {
            val body = ("http://ns.adobe.com/xap/1.0/\u0000" + xmp).toByteArray(Charsets.ISO_8859_1)
            val len = body.size + 2
            write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()))
            write(body)
        }
        write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2)) // SOS
        write(ByteArray(1_000) { 0x11 })
        write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    }.toByteArray()

    @Test
    fun plainJpegIsNotMotion() = assertNull(probe(jpeg()))

    @Test
    fun xmpMicroVideoOffset() {
        val img = jpeg("""<x:xmpmeta><rdf:Description GCamera:MicroVideo="1" GCamera:MicroVideoOffset="${video.size}"/></x:xmpmeta>""")
        val r = probe(img + video)!!
        assertEquals(MotionRange(MotionCodes.JPEG_XMP, img.size.toLong(), video.size.toLong()), r)
    }

    @Test
    fun samsungSefTrailer() {
        val img = jpeg()
        val name = "MotionPhoto_Data".toByteArray()
        val dataHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(0x0A30).putInt(name.size).array()
        val data = dataHeader + name + video
        val dataStart = img.size.toLong()
        val sefStart = dataStart + data.size
        val sefh = ByteBuffer.allocate(12 + 12).order(ByteOrder.LITTLE_ENDIAN)
            .put("SEFH".toByteArray()).putInt(106).putInt(1)
            .putShort(0).putShort(0x0A30).putInt((sefStart - dataStart).toInt()).putInt(data.size)
            .array()
        val tail = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(sefh.size).put("SEFT".toByteArray()).array()
        val r = probe(img + data + sefh + tail)!!
        assertEquals(MotionRange(MotionCodes.JPEG_XMP, dataStart + 8 + name.size, video.size.toLong()), r)
    }

    @Test
    fun heicMpvdBox() {
        fun box(type: String, body: ByteArray) =
            ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        val ftyp = box("ftyp", "heic\u0000\u0000\u0000\u0000mif1heic".toByteArray())
        val meta = box("meta", ByteArray(100))
        val mdat = box("mdat", ByteArray(300))
        val mpvd = box("mpvd", video)
        val r = probe(ftyp + meta + mdat + mpvd)!!
        assertEquals(MotionRange(MotionCodes.HEIC_SEFD, (ftyp.size + meta.size + mdat.size + 8).toLong(), video.size.toLong()), r)
    }
}

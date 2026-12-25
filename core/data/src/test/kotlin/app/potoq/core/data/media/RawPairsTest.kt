package app.potoq.core.data.media

import app.potoq.core.data.media.RawPairs.Row
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 2B-18: 짝은 같은 이름·1초 안·RAW 하나 + JPEG·HEIC 하나. 애매하면 짝 없음. */
class RawPairsTest {
    private val t = 1_700_000_000_000L
    private fun row(id: Long, name: String?, mime: String?, at: Long? = t) = Row(id, name, mime, at)

    @Test fun rawAndJpegWithSameNameAndTimeArePaired() {
        val raw = row(1, "DSC_0001.ARW", "image/x-sony-arw")
        val jpg = row(2, "dsc_0001.jpg", "image/jpeg", t + 400)
        assertThat(RawPairs.pairOf(raw, listOf(jpg))).isEqualTo(jpg)
        assertThat(RawPairs.pairOf(jpg, listOf(raw))).isEqualTo(raw)
        assertThat(RawPairs.isRaw(raw)).isTrue()
        assertThat(RawPairs.isPair(row(3, "IMG_1.dng", null), row(4, "IMG_1.HEIC", "image/heic"))).isTrue()
    }

    @Test fun noFalsePairs() {
        val dng = row(1, "IMG_1.dng", "image/x-adobe-dng")
        assertThat(RawPairs.isPair(dng, row(2, "IMG_1.jpg", "image/jpeg", t + 1_000))).isFalse() // 1초 넘음
        assertThat(RawPairs.isPair(dng, row(2, "IMG_2.jpg", "image/jpeg"))).isFalse() // 다른 이름
        assertThat(RawPairs.isPair(dng, row(2, "IMG_1.jpg", "image/jpeg", null))).isFalse() // 시각 모름
        assertThat(RawPairs.isPair(dng, row(2, null, "image/jpeg"))).isFalse()
        assertThat(RawPairs.isPair(dng, row(2, "IMG_1.png", "image/png"))).isFalse() // JPEG·HEIC 아님
        assertThat(RawPairs.isPair(dng, row(2, "IMG_1.jpg", "image/png"))).isFalse() // 이름과 형식이 어긋남
        assertThat(RawPairs.isPair(dng, row(2, "IMG_1.nef", "image/x-nikon-nef"))).isFalse() // RAW 둘
        assertThat(RawPairs.isPair(row(1, "IMG_1.jpg", "image/jpeg"), row(2, "IMG_1.heic", "image/heic"))).isFalse() // RAW 없음
        assertThat(RawPairs.isPair(row(1, ".dng", null), row(2, ".jpg", null))).isFalse() // 빈 이름
        assertThat(RawPairs.isPair(dng, dng)).isFalse()
    }

    @Test fun twoCandidatesMeanNoPair() {
        val dng = row(1, "IMG_1.dng", "image/x-adobe-dng")
        val jpg = row(2, "IMG_1.jpg", "image/jpeg")
        val heic = row(3, "IMG_1.heic", "image/heic")
        assertThat(RawPairs.pairOf(dng, listOf(jpg, heic))).isNull()
        assertThat(RawPairs.pairOf(jpg, listOf(dng, heic))).isEqualTo(dng)
    }
}

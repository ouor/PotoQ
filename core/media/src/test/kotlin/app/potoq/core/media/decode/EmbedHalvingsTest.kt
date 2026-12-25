package app.potoq.core.media.decode

import app.potoq.core.media.boundary.DecodeRequest
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EmbedHalvingsTest {
    private fun shortBeforeFinal(w: Int, h: Int): Int {
        var short = minOf(w, h)
        repeat(AndroidMediaDecoder.embedHalvings(w, h)) { short /= 2 }
        return short
    }

    @Test fun halvesUntilShortSideBelow448() {
        assertThat(AndroidMediaDecoder.embedHalvings(1000, 750)).isEqualTo(1)
        assertThat(AndroidMediaDecoder.embedHalvings(4000, 3000)).isEqualTo(3)
        assertThat(AndroidMediaDecoder.embedHalvings(300, 300)).isEqualTo(0)
        assertThat(AndroidMediaDecoder.embedHalvings(448, 1000)).isEqualTo(1)
    }

    /** 첫 분석(embed + detail 960)과 공유 사진(embed 만)이 마지막 축소 직전 같은 크기 범위 [224, 448) 에 든다. */
    @Test fun sameRangeWithOrWithoutDetail() {
        for ((w, h) in listOf(4000 to 3000, 4032 to 3024, 3000 to 4000, 8160 to 6120, 1920 to 1080)) {
            for (req in listOf(DecodeRequest(embed = true, detailMaxSide = null), DecodeRequest(embed = true, detailMaxSide = 960))) {
                val s = AndroidMediaDecoder.sampleSize(w, h, req)
                val short = shortBeforeFinal(w / s, h / s)
                assertThat(short).isAtLeast(224)
                assertThat(short).isLessThan(448)
            }
        }
    }
}

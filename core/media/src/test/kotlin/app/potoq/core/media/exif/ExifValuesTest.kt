package app.potoq.core.media.exif

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExifValuesTest {
    @Test fun isoTakesFirstPositive() {
        assertThat(ExifValues.iso("100")).isEqualTo(100)
        assertThat(ExifValues.iso("0,200")).isEqualTo(200)
        assertThat(ExifValues.iso("")).isNull()
        assertThat(ExifValues.iso(null)).isNull()
    }

    @Test fun zeroOrInvalidIsMissing() {
        assertThat(ExifValues.positive(0.0)).isNull()
        assertThat(ExifValues.positive(Double.NaN)).isNull()
        assertThat(ExifValues.positive(0.004)).isEqualTo(0.004)
    }
}

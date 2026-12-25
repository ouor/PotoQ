package app.potoq.core.analysis.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 리뷰 M6 / ARCHITECTURE 12.2-4: 묶음이 바뀌면 EMBED 와 그 뒤 단계 버전이 모두 바뀐다. 같은 묶음이면 늘 같은 값. */
class StageVersionsTest {
    @Test fun bundleChangesEveryModelStage() {
        val a = "sha-a"
        val b = "sha-b"
        assertNotEquals(StageVersions.embed(a), StageVersions.embed(b))
        assertNotEquals(StageVersions.quality(a), StageVersions.quality(b))
        assertNotEquals(StageVersions.ocr(a), StageVersions.ocr(b))
        assertNotEquals(StageVersions.classify(a), StageVersions.classify(b))
        assertEquals(StageVersions.embed(a), StageVersions.embed(a))
        for (v in listOf(StageVersions.embed(a), StageVersions.quality(a), StageVersions.ocr(a), StageVersions.classify(a), StageVersions.embed(null))) {
            assertTrue(v >= 1)
        }
    }
}

package app.potoq.core.testing

import app.potoq.core.model.AlbumType
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S2-07: 종류 칩 7개, 분류 칩은 같은 이름의 자동 분류 앨범과 같은 사진. */
class KindChipTest {
    @Test
    fun sevenKindsAndCategoryChipsMatchCategoryAlbums() {
        assertEquals(7, KindChip.entries.size)
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val s = f.world.current
        for (chip in KindChip.entries.filter { it.category != null }) {
            val album = s.albums.values.first { it.type == AlbumType.CATEGORY && it.category == chip.category }
            val byChip = f.world.filtered(s, MediaFilter(MediaSurface.LIBRARY, kinds = setOf(chip))).map { it.id }.toSet()
            val inAlbum = f.world.albumMembers(s, album)
            assertTrue("$chip has photos", byChip.isNotEmpty())
            val visible = s.visible.map { it.id }.toSet()
            assertEquals("$chip", (inAlbum - album.excluded).intersect(visible), (byChip - album.excluded).intersect(visible))
        }
    }
}

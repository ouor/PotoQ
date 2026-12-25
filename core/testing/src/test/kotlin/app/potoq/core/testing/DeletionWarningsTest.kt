package app.potoq.core.testing

import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S2-12: 경고 시트는 한 장을 한 번만 세고, 그 사진이 든 앨범 이름을 붙인다. */
class DeletionWarningsTest {
    @Test
    fun photoInSeveralAlbumsCountsOnceWithNames() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val s = f.world.current
        val users = s.albums.values.filter { it.type == AlbumType.USER && it.members.isNotEmpty() }
        assertTrue(users.isNotEmpty())
        val id = users.first().members.first()
        val ref = s.byId.getValue(id).item.ref
        val other = s.visible.first { m -> m.id != id && users.none { m.id in it.members } && !m.item.isFavorite && !f.world.isProtected(s, m) }.item.ref

        val w = f.actions.deletionWarnings(listOf(ref, ref, other))
        assertEquals(2, w.total)
        assertEquals(1, w.flaggedCount)
        val photo = w.photos.single()
        assertEquals(ref, photo.ref)
        val names = users.filter { id in it.members }.map { it.name }
        assertEquals(names.sortedBy { it.orEmpty() }, photo.albums.filterNot { it.isProtected }.map { it.name })
        assertTrue(photo.albums.all { it.id is AlbumId.Stored || it.id is AlbumId.Folder })
        assertEquals(s.byId.getValue(id).item.isFavorite, photo.isFavorite)
    }
}

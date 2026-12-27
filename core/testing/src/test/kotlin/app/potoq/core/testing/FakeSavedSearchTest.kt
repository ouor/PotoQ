package app.potoq.core.testing

import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeSavedSearchTest {

    /** 저장한 검색 앨범 = 검색 첫 화면(B-m23). 접힌 "그 밖의 결과"·조건 밖 사진은 들어가지 않는다. */
    @Test
    fun savedSearchAlbumMatchesFirstScreen() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.MEDIUM))
        val library = f.world.current.visible.size
        listOf(
            SearchQuery(text = "눈사람"),
            SearchQuery(text = "눈사람", filter = SearchQuery.DEFAULT_FILTER.copy(kinds = setOf(KindChip.VIDEO))),
        ).forEach { q ->
            val r = f.search.search(q).first { it.phase == SearchPhase.COMPLETE }
            val id = f.search.saveAsAlbum(q, "saved")
            val album = f.world.current.albums.getValue(id)
            val members = f.world.albumMembers(f.world.current, album)
            assertEquals(r.groups.flatMap { g -> g.hits.map { it.item.ref.id } }.toSet(), members)
            assertTrue(members.size <= library)
            // 보관한 저장 검색 앨범도 자기 구성원 계산에서 무한 반복하지 않는다.
            f.world.update { s -> s.copy(albums = s.albums + (id to album.copy(isArchived = true))) }
            f.world.albumMembers(f.world.current, f.world.current.albums.getValue(id))
        }
    }
}

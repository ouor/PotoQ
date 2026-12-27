package app.potoq.core.testing

import app.potoq.core.model.AlbumId
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchSort
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * CYCLE2 S2-01 장수 규칙, LARGE Fake 질의 20개: 결과 헤더 장수([app.potoq.core.model.SearchResult.count]) =
 * 저장한 검색 앨범 타일 장수 = 앨범 안 장수, 모두 라이브러리 장수 이하. 한 사진은 한 번만, 첫 화면 + 접힘 ≤ 라이브러리.
 * (COCO 5천 장 실제 순위 코드 쪽은 :core:index CocoCountRuleTest.)
 */
class SearchCountRuleTest {
    private val queries: List<SearchQuery> = listOf(
        "눈사람", "강아지", "고양이", "바다", "음식", "노을", "수영장", "욕실 타일", "카페 라떼", "벚꽃",
        "등산", "생일 케이크", "자동차", "회계원리 필기", "우유 영수증", "카톡 대화", "쿠팡 주문", "스크린샷", "snowman", "없는말xyz",
    ).mapIndexed { i, t ->
        when (i % 5) {
            3 -> SearchQuery(text = t, filter = SearchQuery.DEFAULT_FILTER.copy(kinds = setOf(KindChip.PHOTO)))
            4 -> SearchQuery(text = t, sort = SearchSort.DATE)
            else -> SearchQuery(text = t)
        }
    }

    @Test fun headerSavedAlbumTileAndAlbumAgree() = runTest {
        val f = FakeDomain(FakeScenario(library = LibrarySize.LARGE))
        val library = f.world.current.visible.size
        queries.forEachIndexed { i, q ->
            val m = assertWithMessage("${q.text} ${q.sort} ${q.filter.kinds}")
            val r = f.search.search(q).first { it.phase == SearchPhase.COMPLETE }
            val shown = r.groups.flatMap { g -> g.hits.map { it.item.ref.id } }
            m.that(shown.toSet()).hasSize(shown.size)
            m.that(r.count).isEqualTo(shown.size)
            m.that(r.count + r.otherCount).isAtMost(library)
            m.that((shown + r.others.map { it.item.ref.id }).toSet()).hasSize(shown.size + r.others.size)

            val id = f.search.saveAsAlbum(q, "saved $i")
            val tile = f.albums.albums().first().smartAlbums.single { it.id == AlbumId.Stored(id) }
            val inside = f.albums.refs(AlbumId.Stored(id), MediaFilter(MediaSurface.ALBUM))
            m.that(tile.count).isEqualTo(r.count)
            m.that(inside.size).isEqualTo(r.count)
            m.that(inside.map { it.id }.toSet()).isEqualTo(shown.toSet())
        }
    }
}

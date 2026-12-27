package app.potoq.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLayoutTest {
    private val layout = TimelineLayout.of(intArrayOf(20261225, 20261224, 20261130), intArrayOf(3, 1, 2))

    @Test
    fun indicesIncludeHeaders() {
        assertEquals(listOf(0, 4, 6), layout.firstIndex.toList())
        assertEquals(9, layout.totalItems)
        assertTrue(layout.isHeader(4))
        assertFalse(layout.isHeader(5))
        assertEquals(2, layout.dayPositionAt(8))
    }

    @Test
    fun monthsGroupDays() {
        assertEquals(listOf(MonthAnchor(202612, 0, 4), MonthAnchor(202611, 6, 2)), layout.months)
    }

    @Test
    fun codecsRoundTrip() {
        val filter = MediaFilter(MediaSurface.SEARCH, kinds = setOf(KindChip.VIDEO), album = AlbumId.Basic(BasicAlbum.FAVORITES), sent = SentFilter.NOT_SENT)
        assertEquals(filter, MediaFilter.decode(filter.encode()))
        val ctx = ViewerContext.Search(SearchQuery("눈사람", filter), MediaRef(7, MediaKind.IMAGE))
        assertEquals(ctx, ViewerContext.decode(ctx.encode()))
        val refs = listOf(MediaRef(1, MediaKind.IMAGE), MediaRef(2, MediaKind.VIDEO))
        assertEquals(refs, MediaRefs.decode(MediaRefs.encode(refs)))
    }
}

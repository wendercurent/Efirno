package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class CatalogLayoutTest {
    // Available grid width excludes rail and margins. A 960dp TV leaves 826dp.
    @Test fun tvDefaultKeepsTwoCardsAndManualChoiceFitsMore() {
        assertEquals(2, cardLayout(826,1f,CardSize.AUTO).columns)
        assertEquals(2, cardLayout(826,1f,CardSize.LARGE).columns)
        assertEquals(3, cardLayout(826,1f,CardSize.MEDIUM).columns)
        assertEquals(4, cardLayout(826,1f,CardSize.COMPACT).columns)
        assertEquals(3, cardLayout(1146,1f,CardSize.AUTO).columns)
        assertTrue(cardLayout(1786,1f,CardSize.AUTO).columns > 3)
    }

    @Test fun scaledTextAndSmallWindowsDoNotForceUnreadableColumns() {
        assertEquals(1, cardLayout(305,1f,CardSize.COMPACT).columns)
        assertEquals(1, cardLayout(0,1f,CardSize.AUTO).columns)
        assertTrue(cardLayout(826,1.4f,CardSize.COMPACT).columns < 4)
        // Two 408dp cards still fit with 130% text. Don't drop to a single TV-wide tile.
        assertEquals(2,cardLayout(826,1.3f,CardSize.AUTO).columns)
        assertEquals(1,cardLayout(826,1.6f,CardSize.AUTO).columns)
        for (w in 200..1900 step 20) {
            val options = CardSize.entries.map { cardLayout(w,1f,it).columns }
            assertTrue(options.all { it > 0 && w / it >= 180 })
            assertTrue(options[1] <= options[2] && options[2] <= options[3])
        }
        assertEquals(CardSize.AUTO, CardSize.saved("unknown"))
        assertEquals(CardSize.AUTO, CardSize.saved(null))
        assertEquals(CardSize.MEDIUM, CardSize.saved(CardSize.MEDIUM.name))
    }

    @Test fun aVisibleBatchSkipsCachedChannelsAndNeverSpillsPastTheViewport() {
        val items = (0..24).map { Channel("c$it","C$it","","RU",emptyList(),emptyList(),emptyList(),false,
            listOf(Source("https://example.org/$it.m3u8"))) }
        val visible = visibleChannels(items,3,21)
        assertEquals(19,visible.size)
        val group = automaticChecks(visible,true,true,4) { it.id !in setOf("c3","c4") }
        assertEquals(listOf("c5","c6","c7","c8"),group.map { it.id })
        assertTrue(visibleChannels(items,0,-1).isEmpty())
        assertTrue(visibleChannels(items,25,30).isEmpty())
        assertEquals(listOf(items.last()),visibleChannels(items,24,28))
        assertEquals(listOf("c20","c21"),automaticChecks(visible,true,true,12) { it.id.removePrefix("c").toInt() >= 20 }.map { it.id })
    }

    @Test fun manualSignalChecksStartAtTheSelectedViewportWithoutDroppingOtherCandidates() {
        val items = (0..48).map { Channel("c$it","C$it","","RU",emptyList(),emptyList(),emptyList(),false,
            listOf(Source("https://host$it.example.org/index.m3u8"))) }
        val targets = manualCheckTargets(items,items.subList(40,48))
        assertEquals(items.subList(40,48),targets.take(8))
        assertEquals(36,targets.size)
        assertEquals(36,targets.distinctBy { it.id }.size)
        assertEquals(items.take(3),manualCheckTargets(items.take(3),items.takeLast(5)))
    }
}

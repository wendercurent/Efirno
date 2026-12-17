package tv.volna.live

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    private val channel = Channel("s.ru", "Самара", "", "RU", listOf("news"),
        listOf("Самарская область"), listOf("UTC+4"), false, listOf(Source("https://example.test",720)))

    @Test fun locationIncludesAliasesAndEnglishWithDeviceLanguageIndependentKeys() {
        val key = Geography.key("Самарская область")
        listOf("самара", "samara", "тольятти", "область самара").forEach { assertTrue(matchesTerms(key, it)) }
        assertFalse(matchesTerms(key, "новосибирск"))
        listOf("russia", "россия", "рф", "ru").forEach { assertTrue(matchesTerms(Geography.countryKey("RU"), it)) }
        assertTrue(matchesTerms(Geography.countryKey("UK"), "британия"))
        assertTrue(Geography.timeLabel("UTC+4", "RU", 0).contains("04:00"))
    }

    @Test fun regionSelectsOnlyUnambiguousZoneAndCanIncludeCountryChannels() {
        val set = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream())
        val national = set.first { it.id == "Russia1.ru" }
        val samara = set.first { it.id == "Russia1.ru@local-samara" }
        val f = Geography.region(set, Filters(), "Самарская область", false)
        assertEquals("UTC+4", f.zone)
        assertTrue(f.matches(samara, false, emptySet()))
        assertFalse(f.matches(national, false, emptySet()))
        val both = f.copy(national = true)
        assertTrue(both.matches(national, false, emptySet()))
        assertFalse(both.matches(national.copy(restricted = true), false, emptySet()))
        assertFalse(both.matches(channel.copy(regions = listOf("Москва")), false, emptySet()))
        assertFalse(both.copy(minHeight = 1080).matches(channel, false, emptySet()))
        val multiple = listOf(channel, channel.copy(zones = listOf("UTC+3")))
        assertEquals("", Geography.region(multiple, f, "Самарская область", false).zone)
        assertEquals("", Geography.region(multiple, f, "", false).zone)
    }

    @Test fun shelvesRespectBoundariesAndMissingProgrammes() {
        val now = 10000000L
        val live = Show(now, now + 3600000, "Новости")
        val upcoming = Show(now + 5400000, now + 6600000, "Фильм")
        val guide = Schedule(mapOf(channel.id to listOf(live, upcoming)))
        assertEquals(live, guide.shelf(channel, Shelf.STARTED, now))
        assertNull(guide.shelf(channel, Shelf.STARTED, now + 900000))
        assertEquals(live, guide.shelf(channel, Shelf.HOUR, now))
        assertEquals(upcoming, guide.shelf(channel, Shelf.SOON, now))
        assertEquals(live, guide.shelf(channel, Shelf.SOON, now-1))
        val later = Schedule(mapOf(channel.id to listOf(upcoming)))
        assertNull(later.shelf(channel, Shelf.SOON, now-1))
        assertNull(guide.shelf(channel, Shelf.LIVE, live.end))
        assertNull(Schedule().shelf(channel, Shelf.SOON, now))
    }

    @Test fun moveWithoutDuplicatesAndBoundIndices() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b","a","c"), orderedIds(ids, "b", -1))
        assertEquals(listOf("b","c","a"), orderedIds(ids, "a", 9))
        assertEquals(listOf("a","c","b"), orderedIds(ids, "b", 2))
        assertEquals(listOf("a","b","d","c"), orderedIds(ids, "d", 2))
    }

    @Test fun scheduleAssociatesPostersWithOneShowAndKeepsFirstTitle() {
        val xml = """<tv><channel id="s.ru"><icon src="https://example.test/channel.jpg"/></channel>
            <programme channel="s.ru" start="20261216150000 +0300" stop="20261216160000 +0300">
                <title>Первая</title><title>First</title><icon src="https://example.test/one.jpg"/>
            </programme>
            <programme channel="s.ru" start="20261216160000 +0300" stop="20261216170000 +0300">
                <icon src="file:///not-an-image"/><title>Вторая</title>
            </programme></tv>"""
        val shows = Guide.parse(xml.byteInputStream(), listOf(channel), 1797422400000L).shows.getValue(channel.id)
        assertEquals("Первая", shows[0].title)
        assertEquals("https://example.test/one.jpg", shows[0].poster)
        assertEquals("", shows[1].poster)
    }
}

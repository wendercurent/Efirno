package tv.volna.live

import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlatformGuideTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = Instant.parse("2026-12-29T02:00:00Z").toEpochMilli()
    private val key = "1234567890abcdef12345678"
    private val direct = listOf(Source("https://example.org/live.m3u8"))
    private val fast = Channel("Fast-123456789abcdef0.us", "TeleFórmula", "", "US", emptyList(),
        emptyList(), emptyList(), false, listOf(Source("https://jmp2.uk/plu-$key.m3u8")))

    private fun url(country: String, path: String) = Guide.sources(country).single { it.endsWith("/$path.xml.gz") }

    private fun xml(id: String, name: String, time: Long): String {
        val df = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return """<tv><channel id="$id"><display-name>$name</display-name></channel>
            <programme channel="$id" start="${df.format(Date(time - 60000))}" stop="${df.format(Date(time + 60000))}">
            <title>News</title></programme></tv>"""
    }

    private fun hits(url: String, id: String, name: String, vararg channels: Channel) =
        Guide.parse(xml(id, name, now).byteInputStream(), channels.toList(), now, sourceUrl = url).shows.keys

    @Test fun platformRequiresIdMarketProviderAndCurrentName() {
        val us = url("US", "PlutoTV/us")
        assertEquals(setOf(fast.id), hits(us, key, "TeleFormula", fast))
        assertTrue(hits(us, key.reversed(), fast.name, fast).isEmpty())
        assertTrue(hits(us, key, "A new channel", fast).isEmpty())
        assertTrue(hits(us, key, fast.name + " +1", fast).isEmpty())
        assertTrue(hits(us, key, fast.name, fast.copy(country = "CA")).isEmpty())
        assertTrue(hits(us, key, fast.name, fast.copy(id = "local:test")).isEmpty())
        assertTrue(hits(us, key, fast.name, fast.copy(restricted = true)).isEmpty())
        assertTrue(hits(us, key, fast.name, fast, fast.copy(id = "Other.us")).isEmpty())
        assertTrue(hits(us, key, fast.name, fast.copy(sources = listOf(Source("https://other.example/plu-$key.m3u8")))).isEmpty())
        assertTrue(hits(url("US", "Roku/all"), key, fast.name, fast).isEmpty())
        assertTrue(hits(url("US", "epg_ripper_US2"), "unrelated", fast.name, fast).isEmpty())
    }

    @Test fun editionsUseTheirOwnFileAndKeepOffsets() {
        val ca = fast.copy(id = "Example.us@CA", name = "Example · CA")
        assertEquals(setOf(ca.id), hits(url("US", "PlutoTV/ca"), key, "Example", ca))
        assertTrue(hits(url("US", "PlutoTV/us"), key, "Example", ca).isEmpty())
        assertTrue(hits(url("US", "PlutoTV/us"), key, fast.name, fast.copy(id = "Example.us@East")).isEmpty())
        assertFalse(PlatformGuide.matches(fast.copy(name = "Example 1"), "Example -1"))
        assertTrue(PlatformGuide.sources("../US").isEmpty())
    }

    @Test fun plexUsesBothHalvesOfIdAndSamsungUsesItsCountryPrefix() {
        val plex = "$key-${key.reversed()}"
        val ch = fast.copy(country = "UK", sources = listOf(Source("https://jmp2.uk/plex-$plex.m3u8")))
        val gb = url("UK", "Plex/gb")
        assertEquals(setOf(ch.id), hits(gb, plex, ch.name, ch))
        assertTrue(hits(gb, key, ch.name, ch).isEmpty())
        val samsung = url("UK", "SamsungTVPlus/gb")
        fun stream(id: String) = ch.copy(sources = listOf(Source("https://jmp2.uk/stvp-$id")))
        assertEquals(setOf(ch.id), hits(samsung, "GB123ABC", ch.name, stream("GB123ABC")))
        assertTrue(hits(samsung, "CA123ABC", ch.name, stream("CA123ABC")).isEmpty())
    }

    @Test fun stationIdsStayWithinTheirSourceAndRegion() {
        val local = fast.copy(id = "Fast-190573e5b54e36a5.ru", name = "Саратов 24 (Саратов)", country = "RU", sources = direct)
        val other = local.copy(id = "Other.ru", name = "Саратов 24")
        assertEquals(setOf(local.id), hits(RegionalGuide.EPGX, "saratov-24", other.name, local, other))
        assertTrue(hits(RegionalGuide.EPGX, "saratov-24", other.name, other).isEmpty())
        assertTrue(hits("https://example.org/xml", "saratov-24", other.name, local).isEmpty())
        val pbs = local.copy(id = "PBS.us@KQED", country = "US", name = "PBS")
        assertEquals(setOf(pbs.id), hits(url("US", "PBS/all"), "KQED", "PBS", pbs))
        assertTrue(hits(url("US", "PBS/all"), "KETS", "PBS", pbs).isEmpty())
        val ua = local.copy(id = "SuspilneOdesa.ua", country = "UA")
        val free = url("UA", "api/epg/ua")
        assertEquals(setOf(ua.id), hits(free, "суспільнеодеса.ua", "Суспільне", ua))
        assertTrue(hits(free, "суспільнеполтава.ua", ua.name, ua).isEmpty())
        assertTrue(hits(free, "суспільнеодеса.ua", ua.name, ua.copy(country = "PL")).isEmpty())
    }

    @Test fun uncompressedTubiCacheIsReadableOfflineAndRejectsRenamedStation() {
        val ch = fast.copy(id = "Fast-983c9c5336bb1cd2.us", name = "HBO Boxing", sources = direct)
        val file = File(folder.root, "guide-US-${StationGuide.TUBI.hashCode()}.xml.gz")
        file.writeText(xml("400000083", ch.name, System.currentTimeMillis()))
        val found = Guide.load(folder.root, listOf(ch), false, network = false, country = "US") { error("No seed") }
        assertEquals("News", found.current(ch.id, System.currentTimeMillis())?.title)
        assertTrue(hits(StationGuide.TUBI, "400000083", "Other", ch).isEmpty())
    }

    @Test fun globalFeedDoesNotReuseAnotherEditionOrUnreviewedId() {
        val source = Guide.sources("KZ").single { it == StationGuide.TV_EPG }
        val ch = fast.copy(id = "Balapan.kz", name = "Balapan", country = "KZ", sources = direct)
        assertTrue(WorldGuide.shared(source))
        assertEquals(setOf(ch.id), hits(source, ch.id, "Balapan HD", ch))
        assertTrue(hits(source, "Balapan.kz@East", ch.name, ch).isEmpty())
        val other = ch.copy(id = "Unreviewed.kz")
        assertTrue(hits(source, other.id, other.name, other).isEmpty())
    }

    @Test fun indexExpiresWhenTheStreamIdChanges() {
        val file = folder.newFile()
        fun read(ch: Channel, onParse: () -> Schedule) = GuideCache.read(file, listOf(ch), now, "ru", parse = onParse)
        val schedule = Schedule(mapOf(fast.id to listOf(Show(now, now + 60000, "Live"))))
        read(fast) { schedule }
        assertTrue(read(fast) { error("Should be cached") }.hasCurrent(now))
        val moved = fast.copy(sources = listOf(Source("https://jmp2.uk/plu-${key.reversed()}.m3u8")))
        assertFalse(read(moved) { Schedule() }.hasCurrent(now))
    }

    @Test fun conflictingGridsAndMissingListingsLeaveRoomForAValidBackup() {
        val url = url("US", "PlutoTV/us")
        val source = xml(key, fast.name, now)
        fun listing(body: String) = Guide.parse(body.byteInputStream(), listOf(fast), now, sourceUrl = url)
        fun extra(title: String) = source.replace("</tv>", xml(key, fast.name, now + 30000)
            .substringAfter("</channel>").replace("News", title))
        assertTrue(listing(source.replace("News", "To Be Announced")).shows.isEmpty())
        assertEquals(1, listing(extra("News")).shows.getValue(fast.id).size)
        val conflict = listing(extra("Other station"))
        assertTrue(conflict.shows.isEmpty())
        assertEquals("News", Guide.supplement(conflict, listing(source)).current(fast.id, now)?.title)
    }
}

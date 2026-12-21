package tv.volna.live

import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class UpgradeTest {
    private val sample = Channel("One.uk","One","","UK",emptyList(),emptyList(),emptyList(),false,
        listOf(Source("https://a.example/one.m3u8"),Source("https://a.example/two.m3u8"),
            Source("https://b.example/three.m3u8")))

    @Test fun stableUpdateIsOfferedToBothPublishedAndLocalBuilds() {
        val stable = "v2.5.0"
        assertTrue(Updates.newer(stable, "2.2.0"))
        assertTrue(Updates.newer(stable, "2.3.0-beta.3"))
        assertTrue(Updates.newer(stable, "2.5.0-beta.1"))
        assertFalse(Updates.newer(stable, "2.5.0"))
        assertFalse(Updates.newer("v2.5.0-beta.1", "2.5.0"))
    }

    @Test fun rememberedPlaybackWinsUnlessFailedAndRetriesUseOtherHosts() {
        val last = sample.sources[1].url
        assertEquals(1,preferredSource(sample, emptySet(),last,0) { Signal.UNKNOWN })
        assertEquals(0,preferredSource(sample, emptySet(),last,0) {
            if (it.url == last) Signal.FAILED else Signal.RESPONDS
        })
        assertEquals(2,preferredSource(sample, setOf(0),null,0) { Signal.UNKNOWN })
        assertEquals(2,preferredSource(sample, emptySet(),null,0) {
            if (it.url == sample.sources.last().url) Signal.VIDEO else Signal.RESPONDS
        })
    }

    @Test fun tripRotatesCountriesSkipsFailedAndNeverOpensLocked() {
        val channels = listOf(sample,sample.copy(country="RU",id="Two.ru"),
            sample.copy(country="RU",id="secret",restricted=true),sample.copy(country="UK",id="down"))
        val tour = WorldTour(channels,Random(10))
        val choices = List(30) { tour.draw { if (it.id == "down") Signal.FAILED else Signal.UNKNOWN }!! }
        assertEquals(setOf("One.uk","Two.ru"),choices.map { it.id }.toSet())
        assertTrue(choices.zipWithNext().all { it.first.country != it.second.country })
        assertNull(tour.draw { Signal.FAILED })
        assertNull(WorldTour(emptyList()).draw { Signal.UNKNOWN })
    }

    @Test fun mappingCanBeReset() {
        assertEquals(ArrowAction.GUIDE, ArrowAction.read("GUIDE",ArrowAction.NEXT))
        assertEquals(ArrowAction.NEXT, ArrowAction.read("obsolete",ArrowAction.NEXT))
        assertEquals(ArrowAction.PREVIOUS, ArrowAction.read(null,ArrowAction.PREVIOUS))
    }

    @Test fun updateOrderAndTrustedAssets() {
        assertTrue(Updates.newer("v2.1.0-beta.10","2.1.0-beta.2"))
        assertTrue(Updates.newer("2.1.0","2.1.0-rc.3"))
        assertFalse(Updates.newer("v2.1.0-beta.1","2.1.0"))
        assertFalse(Updates.newer("v2.1.0-beta.1","2.1.0-beta.1"))
        assertFalse(Updates.newer("../v8.1.0","2.0.0"))
        fun release(tag: String, home: String = Updates.HOME, draft: Boolean = false) =
            """{"draft":$draft,"tag_name":"$tag","assets":[{"browser_download_url":"$home/releases/download/$tag/Efirno.apk",
                "digest":"sha256:${"f".repeat(64)}"}]}"""
        val json = listOf(release("v9.0.1","https://example.org"),release("v8.0.0",draft=true),
            release("v2.1.0-beta.3"),release("v2.0.1")).joinToString(",","[","]")
        assertEquals("v2.1.0-beta.3", Updates.latest(json).tag)
    }

    @Test fun guideMatchesForeignIdsAndAddsOnlyUnoccupiedTime() {
        val uk = Guide.sources("UK")
        assertTrue(uk.first().endsWith("unitedkingdom.xml.gz"))
        assertTrue(uk.drop(1).any { it.endsWith("epg_ripper_UK1.xml.gz") })
        assertTrue(Guide.sources("RU").size > 1)
        assertTrue(Guide.sources("../foo").isEmpty())
        val xml = """<tv><channel id="one.uk"><display-name>Other</display-name></channel>
            <programme channel="one.uk" start="20261216150000 +0300" stop="20261216160500 +0300">
            <title>News</title></programme></tv>"""
        val now = 1797422400000L
        val live = Guide.parse(xml.byteInputStream(), listOf(sample),now)
        val item = live.current(sample.id,now)!!
        val next = Show(item.end,item.end + 600000L,"Weather")
        val backup = Schedule(mapOf(sample.id to listOf(item.copy(start = now + 1,title = "Other"),next)))
        val all = Guide.supplement(live,backup)
        assertEquals(listOf(item,next),all.shows[sample.id])
    }

    @Test fun localProviderSmokeTestWhenConfigured() {
        val dir = System.getenv("EFIRNO_FEED_FIXTURES")?.let(::File) ?: return
        val channels = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream())
        val now = System.currentTimeMillis()
        for ((file,code) in listOf("openuk.gz" to "UK","epgrulite.gz" to "RU","openru.gz" to "RU")) {
            val result = GZIPInputStream(File(dir,file).inputStream().buffered()).use { input ->
                Guide.parse(input,channels.filter { it.country == code },now)
            }
            val count = result.shows.keys.count { result.current(it,now) != null }
            println("Active listings $file ($code) = $count")
            assertTrue(count > 0)
        }
        assertTrue(Updates.latest(File(dir,"gh.json").readText()).tag.isNotBlank())
    }
}

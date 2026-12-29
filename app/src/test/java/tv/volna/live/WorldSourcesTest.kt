package tv.volna.live

import java.io.File
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class WorldSourcesTest {
    private val key = "66b646f9cd0d3100086af83c"
    private val address = "https://jmp2.uk/plu-$key.m3u8"
    private val edition = "Pluto-$key.us"
    private val reviewed = "$edition\t60 Minutes\tnews\tfalse\t$address"

    @Test fun additionsRequireExplicitMetadataAndCannotReassignOtherFeeds() {
        val dir = java.nio.file.Files.createTempDirectory("world").toFile()
        try {
            dir.resolve("channels.json").writeText("""[
                {"id":"City.ca","country":"CA","name":"City","is_nsfw":false},
                {"id":"East.us","country":"US","name":"East","is_nsfw":false},
                {"id":"Missing.us","country":"US","name":"Missing"},
                {"id":"Blocked.us","country":"US","name":"Blocked","is_nsfw":false},
                {"id":"Closed.us","country":"US","name":"Closed","closed":"2025","is_nsfw":false}
            ]""")
            dir.resolve("feeds.json").writeText("""[
                {"channel":"City.ca","id":"HD","name":"HD"},
                {"channel":"East.us","id":"Boston","name":"Boston"},
                {"channel":"Missing.us","id":"SD"},{"channel":"Blocked.us","id":"SD"},{"channel":"Closed.us","id":"SD"}
            ]""")
            val streams = dir.resolve("streams.json")
            streams.writeText("""[
                {"channel":null,"title":"60 Minutes","url":"$address"},
                {"channel":"East.us","feed":"Boston","url":"https://tv.example/boston.m3u8"}
            ]""")
            val block = dir.resolve("blocklist.json")
            block.writeText("""[{"channel":"Blocked.us"}]""")
            dir.resolve("atlas.m3u").writeText("""#EXTM3U
                #EXTINF:-1 tvg-id="City.ca@HD",City [Geo-blocked]
                https://tv.example/city.m3u8
                #EXTINF:-1 tvg-id="City.ca@HD",City
                https://tv.example/boston.m3u8
                #EXTINF:-1 tvg-id="City.ca@HD",City
                https://tv.example/city.m3u8?token=temporary
                #EXTINF:-1 tvg-id="City.ca@HD",City
                #KODIPROP:inputstream.adaptive.license_type=example
                https://tv.example/protected.mpd
                #EXTINF:-1 tvg-id="City.ca@HD" tvg-country="US",City
                https://tv.example/wrong-country.m3u8
                #EXTINF:-1 tvg-id="East.us@West",East
                https://tv.example/wrong-region.m3u8
                #EXTINF:-1 tvg-id="Missing.us",Missing
                https://tv.example/missing.m3u8
                #EXTINF:-1 tvg-id="Closed.us",Closed
                https://tv.example/closed.m3u8
                #EXTINF:-1 tvg-id="Blocked.us",Blocked
                https://tv.example/blocked.m3u8
            """)
            fun rows(line: String = reviewed) =
                Importer.compile(dir,emptyMap(),emptyMap(),listOf(line)).associateBy { it.id }
            val all = rows()
            assertEquals(setOf("City.ca","East.us@Boston",edition),all.keys)
            assertEquals("https://tv.example/city.m3u8",all.getValue("City.ca").sources.single().url)
            assertTrue(all.getValue("City.ca").sources.single().geo)
            assertEquals(listOf("news"),all.getValue(edition).categories)
            assertTrue(all.getValue(edition).sources.single().geo)
            assertFalse(edition in rows(reviewed.replace("false","")))
            assertFalse(edition in rows(reviewed.replace("60 Minutes","Different show")))
            assertFalse(edition in rows(reviewed.replace("false","true")))
            block.writeText("""[{"channel":"$edition"}]""")
            assertFalse(edition in rows())
            block.writeText("[]")
            streams.writeText("""[{"channel":"East.us","feed":"Boston","title":"60 Minutes","url":"$address"}]""")
            assertFalse(edition in rows())
        } finally { dir.deleteRecursively() }
    }

    private val now = xmlTime("20261224140000 +0000", Calendar.getInstance(TimeZone.getTimeZone("UTC")))
    private fun channel(id: String) = Channel(id,"City"," [xmltv=linked]",id.substringBefore('@').takeLast(2).uppercase(),
        listOf("news"),emptyList(),emptyList(),false,listOf(Source(address)))
    private fun read(url: String, candidates: List<Channel>, vararg ids: String): Schedule {
        val xml = "<tv>" + ids.joinToString("") { """<channel id="$it"><display-name>City</display-name></channel>""" } +
            ids.joinToString("") { """<programme channel="$it" start="20261224130000 +0000" stop="20261224150000 +0000"><title>$it</title></programme>""" } + "</tv>"
        return Guide.parse(xml.byteInputStream(), candidates, now, preferred="en",sourceUrl=url)
    }

    @Test fun internationalIdsKeepTheCountryLanguageAndEdition() {
        val us = WorldGuide.sources("US")
        assertTrue(WorldGuide.sources("IN").any { it.endsWith("/in.xml.gz") })
        assertTrue(WorldGuide.sources("../US").isEmpty())
        assertTrue(WorldGuide.sources("RU").any { "programtv.ru" in it })
        val city = channel("City.us")
        for (url in us) {
            assertTrue(read(url,listOf(city),"City.ca","City.us@Pacific","linked","").shows.isEmpty())
            val right = read(url,listOf(city),"City.us@FHD")
            assertEquals("City.us@FHD",right.current(city.id,now)?.title)
            assertTrue(read(url,listOf(city.copy(restricted=true)),city.id).shows.isEmpty())
            assertTrue(read(url,listOf(channel("City.us@East")),"City.us@HD").shows.isEmpty())
            assertEquals("kanya" in url,edition in read(url,listOf(channel(edition)),key).shows)
        }
        assertTrue(read("",listOf(channel(edition)),"City").shows.isEmpty())
        assertTrue(read("",listOf(city),"linked").shows.containsKey(city.id))
    }

    @Test fun regionalAliasesOnlyApplyToTheirProviderAndCity() {
        val poltava = channel("SuspilnePoltava.ua")
        val zhytomyr = channel("SuspilneZhytomyr.ua").copy(name="Another city")
        val regional = Guide.sources("UA").single { it.endsWith("UA1.xml.gz") }
        val id = "Суспільне.Полтава.[UA-UA].ua"
        assertEquals(setOf(poltava.id),read(regional,listOf(poltava,zhytomyr),id).shows.keys)
        assertTrue(read(WorldGuide.sources("UA").first(),listOf(poltava,zhytomyr),id).shows.isEmpty())
        val es = channel("CanalTerrassa.es")
        val teleonline = WorldGuide.sources("ES").single { "teleonline" in it }
        assertEquals(setOf(es.id),read(teleonline,listOf(es),"Canal Terrassa").shows.keys)
        assertTrue(read(teleonline,listOf(es),"Canal Terrassa +1").shows.isEmpty())
    }

    @Test fun worldCacheIsSharedButListingsStayInTheSelectedCountry() {
        val dir = java.nio.file.Files.createTempDirectory("shared-guide").toFile()
        try {
            val url = WorldGuide.sources("IN").first { WorldGuide.shared(it) }
            assertTrue(url in Guide.sources("US"))
            val saved = File(dir,"guide-world-" + url.hashCode() + ".xml.gz")
            val format = java.text.SimpleDateFormat("yyyyMMddHHmmss Z",java.util.Locale.ROOT)
            val instant = System.currentTimeMillis()
            val start = format.format(java.util.Date(instant-60000L))
            val end = format.format(java.util.Date(instant+3600000L))
            val channels = listOf(channel("City.us"),channel("City.in"))
            java.util.zip.GZIPOutputStream(saved.outputStream()).bufferedWriter().use { writer ->
                writer.write("<tv>")
                for (ch in channels) writer.write("""<channel id="${ch.id}"/>""")
                for (ch in channels) writer.write("""<programme channel="${ch.id}" start="$start" stop="$end"><title>${ch.id}</title></programme>""")
                writer.write("</tv>")
            }
            for (ch in channels) {
                val result = Guide.load(dir,channels,false,network=false,country=ch.country,preferred="en") {
                    error("No seed needed")
                }
                assertEquals(setOf(ch.id),result.shows.keys)
                assertEquals(ch.id,result.current(ch.id,instant)?.title)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun bundledRegistryHasUniqueAddressesAndExplicitRatings() {
        val lines = File("src/main/assets/editions.tsv").readLines().filterNot { it.startsWith("#") }
        val ids = hashSetOf<String>()
        val addresses = hashSetOf<String>()
        for (line in lines) {
            val (id,title,genre,rating,url) = line.split('\t')
            assertTrue(Importer.isEdition(id) && ids.add(id))
            assertEquals("false",rating)
            assertTrue(genre.isNotBlank() && !Importer.sensitiveStream(title,url))
            assertTrue(url.startsWith("https://") && url.endsWith(".m3u8") && addresses.add(url))
        }
        val bundled = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream())
        assertTrue(bundled.any { it.id in ids })
        assertTrue(bundled.any { it.id == "GBNTV.gd" && it.country == "GD" })
        val backups = File("src/main/assets/fast.tsv").readLines().filterNot { it.startsWith("#") }
            .map { it.split('\t') }.map { it[0] to it[5] }.toSet()
        assertTrue(bundled.filter { Importer.isEdition(it.id) }.all { channel ->
            channel.id in ids && channel.sources.first().url in addresses &&
                channel.sources.drop(1).all { (channel.id to it.url) in backups }
        })
    }
}

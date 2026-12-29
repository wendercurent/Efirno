package tv.volna.live

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SnapshotTest {
    private val dir = File(System.getenv("EFIRNO_SNAPSHOT_DATA") ?: "../.tools/data")
    private val asset = File("src/main/assets/catalog.bin")

    // Keep signed URLs and device-specific parameters out of the public, long-lived snapshot.
    // A runtime refresh can still use the current links supplied by the upstream directory.
    private val transientLink = Regex(
        """(?i)eyJ[\w-]+\.|[?&/;](?:[\w.-]*token|[\w.-]*auth[\w.-]*|hdnt[ls]|(?:api[_-]?)?key|""" +
            """pass(?:word)?|secret|signature|sign|ticket|session(?:id)?|admin|account|user(?:name)?|""" +
            """[\w.-]*uuid|(?:ads\.)?device_?id|advertisingid|rdid)="""
    )

    private fun publishable(url: String) = !transientLink.containsMatchIn(url)

    @Test fun excludesTemporaryLinksFromSnapshot() {
        assertTrue(publishable("https://tv.example/index.m3u8?id=123&quality=hd"))
        assertFalse(publishable("https://tv.example/index.m3u8?id=123&access_token=example"))
        assertFalse(publishable("https://tv.example/index.m3u8?Auth_Key=example"))
        assertFalse(publishable("https://tv.example/eyJabc.def.ghi/index.m3u8"))
    }

    @Test fun generate() {
        assumeTrue(System.getenv("VOLNA_GENERATE") == "1")
        val subdivisions = mutableMapOf<String, String>()
        File(dir, "subdivisions.json").rows { subdivisions[it.str("code")] = it.str("name") }
        val cities = mutableMapOf<String, String>()
        File(dir, "cities.json").rows {
            if (it.str("subdivision").isNotEmpty()) cities[it.str("code")] = it.str("subdivision")
        }
        val editions = File(asset.parent, "editions.tsv").readLines()
        val channels = File(asset.parent, "fast.tsv").useLines {
            Importer.compile(dir, subdivisions, cities, editions, it)
        }.mapNotNull { channel ->
            val sources = channel.sources.filter { publishable(it.url) && publishable(it.referer) }
            if (sources.isEmpty()) null else channel.copy(sources = sources, logos = channel.logos.filter(::publishable))
        }
        assertTrue(channels.size > 2000)
        CatalogFile.write(channels, asset)
        val geo = File(asset.parent, "geo.tsv")
        geo.bufferedWriter().use { out ->
            subdivisions.forEach { (k, v) -> out.write(k + "\t" + v + "\n") }
            cities.filterKeys { it.startsWith("RU") }.forEach { (k, v) -> out.write(k + "\t" + v + "\n") }
        }
        assertEquals(channels, CatalogFile.read(asset.inputStream()))
        val xml = File("../.tools/feeds/today.xmltv.gz")
        if (xml.isFile) {
            val now = System.currentTimeMillis()
            val schedule = java.util.zip.GZIPInputStream(xml.inputStream()).use { Guide.parse(it, channels, now) }
            if (schedule.hasCurrent(now) && System.getenv("EFIRNO_LOCAL_GUIDE") == "1") {
                val week = java.util.zip.GZIPInputStream(xml.inputStream()).use { Guide.parse(it, channels, now, 7) }
                val dest = File(asset.parent, "local-guide.bin")
                java.io.DataOutputStream(java.util.zip.GZIPOutputStream(dest.outputStream()).buffered()).use { out ->
                    out.writeLong(week.shows.values.maxOf { list -> list.maxOf { it.end } })
                    out.writeInt(week.shows.size)
                    week.shows.forEach { (id, list) ->
                        out.writeUTF(id)
                        out.writeInt(list.size)
                        list.forEach { out.writeLong(it.start); out.writeLong(it.end); out.writeUTF(it.title) }
                    }
                }
                assertEquals(schedule.shows, Guide.initial(dest.inputStream(), channels, now).shows)
            }
            println("EPG titles: " + schedule.shows.size + ", current: " +
                schedule.shows.keys.count { schedule.current(it, now) != null })
        }
        println("Channels: " + channels.size + ", RU: " + channels.count { it.country == "RU" } +
            ", countries: " + channels.map { it.country }.toSet().size +
            ", logos: " + channels.count { it.logos.isNotEmpty() } +
            ", restricted: " + channels.count { it.restricted } +
            ", Free-TV: " + channels.sumOf { c -> c.sources.count { it.freeTv } })
    }

    @Test fun packagedData() {
        val channels = CatalogFile.read(asset.inputStream())
        assertTrue(channels.size > 2000)
        assertEquals(channels.size, channels.map { it.id }.distinct().size)
        assertTrue(channels.any { it.country == "RU" && "Самарская область" in it.regions })
        assertTrue(channels.count { it.logos.isNotEmpty() } > 1000)
        assertTrue(channels.filter { it.restricted }.all { it.logos.isEmpty() })
        assertTrue(channels.all { it.sources.isNotEmpty() && it.sources.all { s -> Importer.usable(s.url) } })
        assertTrue(channels.all { c ->
            c.sources.all { publishable(it.url) && publishable(it.referer) } && c.logos.all(::publishable)
        })
        assertTrue(channels.none { it.restricted && Filters(country = "").matches(it, false, setOf(it.id)) })
    }
}

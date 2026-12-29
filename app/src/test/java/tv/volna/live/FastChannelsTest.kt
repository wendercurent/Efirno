package tv.volna.live

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FastChannelsTest {
    private val url = "https://jmp2.uk/stvp-US12345678"
    private val id = "Fast-0123456789abcdef.us"
    private val row = "$id\tRiver\tnews\tfalse\tsamsungtvplus\t$url\t-"
    private val original = Channel("Lake.us", "Lake", "", "US", listOf("general"), emptyList(),
        emptyList(), false, listOf(Source("https://tv.example/lake.m3u8")))

    @Test fun newStationsRequirePublicUrlsExplicitRatingsAndMatchingMarkets() {
        val rows = FastChannels.merge(emptyList(), sequenceOf(row, row))
        assertEquals(id, rows.single().id)
        assertTrue(rows.single().sources.single().geo)
        assertEquals("application/x-mpegURL", liveMime(url))
        assertNull(liveMime("https://elsewhere.example/stvp-US12345678"))
        val invalid = sequenceOf(
            row.replace("false", "true"), row.replace("false", ""), row.replace("River", "18+"),
            row.replace("news", "xxx"), row.replace(".us", ".ca"), row.replace(url, "$url?token=1"),
            row.replace(url,"https://tv.example/master.m3u8"), row.replace("samsungtvplus", "roku"),
            row.replace("samsungtvplus", "uslg").replace(url,"https://192.168.1.1/master.m3u8"),
            row.replace("samsungtvplus", "uslg").replace(url,"https://user:pass@tv.example/main.m3u8"),
            row.replace(id, "Removed.us"), row.replace("River", "lake")
        )
        assertEquals(listOf(original), FastChannels.merge(listOf(original), invalid))
        assertTrue(FastChannels.merge(emptyList(), sequenceOf(row), blocked = setOf(id)).isEmpty())
        assertTrue(FastChannels.merge(emptyList(), sequenceOf(row), assigned = setOf(url)).isEmpty())
    }

    @Test fun backupsAreBoundToOneExistingUnrestrictedChannelAndPreserveItsPriority() {
        val backup = row.replace(id, original.id).replace("River", "Lake")
        val first = FastChannels.merge(listOf(original), sequenceOf(backup, row))
        assertEquals(original.sources + Source(url, geo = true), first.single().sources)
        assertEquals(first, FastChannels.merge(first, sequenceOf(backup, row)))
        for (channel in listOf(original.copy(restricted = true), original.copy(name = "New name"),
            original.copy(id = "Lake.us@West"), original.copy(country = "CA"))) {
            assertEquals(listOf(channel), FastChannels.merge(listOf(channel), sequenceOf(backup)))
        }
        assertEquals(listOf(original), FastChannels.merge(listOf(original), sequenceOf(backup),
            blocked = setOf(original.id)))
    }

    @Test fun regionalStationsCarryLocationAndMeasuredVideoHeight() {
        val regional = row.replace(".us", ".ru").replace("samsungtvplus", "regional")
            .replace(url, "https://tv.cdn.ngenix.net/hls/omsk/variant.m3u8") + "\tRU-OMS\t1080"
        val channel = FastChannels.merge(emptyList(), sequenceOf(regional)).single()
        assertEquals(listOf("Омская область"), channel.regions)
        assertEquals(listOf("UTC+6"), channel.zones)
        assertEquals(1080, channel.bestHeight)
        assertTrue(FastChannels.merge(emptyList(), sequenceOf(regional.replace("1080","0"),
            regional.replace("RU-OMS","US-CA"),regional.replace("ngenix.net","example.net"))).isEmpty())
        val city = channel.copy(id = "River.ru@Omsk", sources = original.sources)
        val backup = regional.replace(channel.id, city.id)
        assertEquals(2, FastChannels.merge(listOf(city), sequenceOf(backup)).single().sources.size)
        assertEquals(listOf(city), FastChannels.merge(listOf(city), sequenceOf(backup),
            blocked = setOf("River.ru")))
    }

    @Test fun registryHasUniqueUrlsValidSourcesAndReproducibleIds() {
        val lines = File("src/main/assets/fast.tsv").readLines().filterNot { it.startsWith('#') }
        val fields = lines.map { it.split('\t') }
        assertEquals(lines.size, fields.map { it[5] }.distinct().size)
        val locals = fields.filter { it[0].startsWith("Fast-") }
        val rows = FastChannels.merge(emptyList(), lines.asSequence())
        assertEquals(locals.map { it[0] }.toSet(), rows.map { it.id }.toSet())
        assertEquals(locals.size, rows.sumOf { it.sources.size })
        assertTrue(rows.all { channel -> channel.sources.all { liveMime(it.url) == "application/x-mpegURL" } })
        val bundled = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream())
        assertTrue(FastChannels.included(bundled))
        assertEquals(bundled, FastChannels.merge(bundled, lines.asSequence()))
    }
}

package tv.volna.live

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogTest {
    @get:Rule val folder = TemporaryFolder()

    private fun compile(): List<Channel> {
        val dir = folder.root
        File(dir, "blocklist.json").writeText("""[{"channel":"blocked.ru","reason":"dmca"}]""")
        File(dir, "channels.json").writeText("""[
            {"id":"a.ru","country":"RU","name":"First","alt_names":["Первый"],"categories":["news"],"is_nsfw":false},
            {"id":"b.ru","country":"RU","name":"Second","categories":["news"],"is_nsfw":true},
            {"id":"c.ru","country":"RU","name":"Third","categories":["xxx"],"is_nsfw":false},
            {"id":"x.ru","country":"RU","name":"Test 18+","is_nsfw":false},
            {"id":"y.ru","country":"RU","name":"No rating"},
            {"id":"blocked.ru","country":"RU","name":"Blocked","is_nsfw":false}
        ]""")
        File(dir, "streams.json").writeText("""[
            {"channel":"a.ru","feed":"SD","url":"https://test.example/a.m3u8","quality":"480p"},
            {"channel":"a.ru","feed":"HD","url":"https://test.example/b.m3u8","quality":"1080p"},
            {"channel":"a.ru","feed":"HD","url":"https://test.example/b.m3u8","quality":"1080p"},
            {"channel":"a.ru","feed":"Plus4","url":"https://test.example/shift.m3u8"},
            {"channel":"b.ru","url":"https://test.example/c.m3u8"},
            {"channel":"c.ru","url":"https://test.example/d.m3u8"},
            {"channel":"x.ru","url":"https://test.example/e.m3u8"},
            {"channel":"y.ru","url":"https://test.example/f.m3u8"},
            {"channel":"blocked.ru","url":"https://test.example/g.m3u8"},
            {"channel":null,"url":"https://test.example/h.m3u8"}
        ]""")
        File(dir, "feeds.json").writeText("""[
            {"channel":"a.ru","id":"HD","name":"HD","broadcast_area":["s/RU-SAM"],"timezones":["Europe/Kaliningrad"]},
            {"channel":"a.ru","id":"Plus4","name":"+4","broadcast_area":["c/RU"],"timezones":["Europe/Moscow"]}
        ]""")
        File(dir, "free.m3u").writeText("""
            #EXTM3U
            #EXTINF:-1 tvg-id="a.ru",First
            https://test.example/free.m3u8
            #EXTINF:-1 tvg-id="blocked.ru",Blocked
            https://test.example/no.m3u8
        """.trimIndent())
        return Importer.compile(dir, emptyMap(), emptyMap())
    }

    @Test fun mergesResolutionsButKeepsTimeshifts() {
        val result = compile()
        val first = result.single { it.id == "a.ru" }
        assertEquals("Первый", first.name)
        assertEquals(listOf(1080, 480, 0), first.sources.map { it.height })
        assertTrue(first.sources.last().freeTv)
        assertEquals(listOf("UTC+4"), first.zones)
        assertEquals(listOf("Самарская область"), first.regions)
        val shift = result.single { it.id == "a.ru@Plus4" }
        assertEquals(listOf("UTC+7"), shift.zones)
        assertEquals(1, shift.sources.size)
        val filters = Filters(category = "news", region = "Самарская область", query = "перв")
        assertEquals(listOf(first), result.filter { filters.matches(it, false, emptySet()) })
    }

    @Test fun missingOrRestrictedDataIsNeverVisibleByAccident() {
        val result = compile()
        assertEquals(5, result.size)
        assertEquals(setOf("x.ru", "b.ru", "c.ru"), result.filter { it.restricted }.map { it.id }.toSet())
        assertFalse(result.any { it.id == "blocked.ru" || it.id == "y.ru" })
        val hidden = result.single { it.id == "b.ru" }
        val filters = Filters(favoritesOnly = true, query = "second")
        assertTrue(filters.matches(hidden, true, setOf(hidden.id)))
        assertFalse(filters.matches(hidden, false, setOf(hidden.id)))
        assertFalse(Filters(category = "xxx").matches(hidden, false, emptySet()))
    }

    @Test fun malformedLinks() {
        listOf("file:///data/data", "content://test.foo", "http://localhost/test", "http://127.0.0.1/x",
            "https://192.168.10.11/s", "https://host@stream.example/").forEach {
            assertFalse(Importer.usable(it))
        }
    }

    @Test fun pinNeedsCorrectDigitsAndUniqueSalt() {
        assertFalse(Pin.valid("123"))
        assertFalse(Pin.valid("12xy"))
        val hash = Pin.create("125678")
        assertTrue(Pin.verify("125678", hash))
        assertFalse(Pin.verify("125679", hash))
        assertFalse(hash.contentEquals(Pin.create("125678")))
    }

    @Test fun reviewedStreamsNeedOpenUnblockedMetadataAndKeepTheirRegion() {
        val dir = folder.root
        File(dir,"blocklist.json").writeText("""[{"channel":"GOOD.au"}]""")
        File(dir,"channels.json").writeText("""[
            {"id":"KVFTV.fo","country":"FO","name":"KVF TV","is_nsfw":false},
            {"id":"GOOD.au","country":"AU","name":"GOOD.","is_nsfw":false},
            {"id":"LMN.au","country":"AU","name":"LMN","closed":"2024-01-01","is_nsfw":false},
            {"id":"Channel9.au","country":"AU","name":"Channel 9","is_nsfw":false}
        ]""")
        File(dir,"streams.json").writeText("[]")
        File(dir,"feeds.json").writeText("""[{"channel":"Channel9.au","id":"Sydney","name":"Sydney","broadcast_area":["s/AU-NSW"]}]""")
        val channels = Importer.compile(dir,emptyMap(),emptyMap())
        assertEquals(setOf("KVFTV.fo","Channel9.au@Sydney"),channels.map { it.id }.toSet())
        assertTrue(channels.single { it.country == "AU" }.name.contains("Sydney"))
        assertTrue(channels.flatMap { it.sources }.all { Importer.usable(it.url) })
    }
}

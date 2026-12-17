package tv.volna.live

import java.io.File
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    private val channel = Channel("scifi.ru", ".sci-fi", "SyFy", "RU", listOf("other"),
        emptyList(), emptyList(), false, listOf(Source("https://test.example/show.m3u8")))

    @Test fun scheduleRespectsOffsetsExpiryAndRestrictedChannels() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val now = xmlTime("20261216150000 +0300", cal)
        assertEquals(1797422400000L, now)
        assertEquals(now, xmlTime("20261216070000 -0500", cal))
        val xml = """<?xml version="1.0"?>
          <tv>
            <channel id="01"><display-name>.sci-fi HD</display-name></channel>
            <channel id="locked.ru"><display-name>Locked</display-name></channel>
            <programme channel="01" start="20261216120000 +0300" stop="20261216150000 +0300"><title>Конец</title></programme>
            <programme channel="01" start="20261216160500 +0300" stop="20261216170000 +0300"><title>Сериал «Полёт»</title></programme>
            <programme channel="01" start="20261216150000 +0300" stop="20261216160500 +0300"><title>Фильм &amp; кино</title></programme>
            <programme channel="01" start="20261217160500 +0300" stop="20261217170000 +0300"><title>За пределами суток</title></programme>
            <programme channel="locked.ru" start="20261216150000 +0300" stop="20261216160500 +0300"><title>Hidden</title></programme>
          </tv>"""
        val hidden = channel.copy(id = "locked.ru", name = "Locked", restricted = true)
        val schedule = Guide.parse(xml.byteInputStream(), listOf(channel, hidden), now)
        assertEquals(setOf(channel.id), schedule.shows.keys)
        assertEquals(2, schedule.shows.getValue(channel.id).size)
        val live = schedule.current(channel.id, now)!!
        assertEquals("Фильм & кино", live.title)
        val next = schedule.next(channel.id, now)!!
        assertEquals(next, schedule.match(channel.id, searchTerms("Полет СЕРИАЛ"), now))
        assertEquals(next, schedule.current(channel.id, live.end))
        assertNull(schedule.match(channel.id, "кино", live.end))
        assertFalse(Filters(query = "фильм", guideOnly = true).matches(hidden, false, setOf(hidden.id), live))
    }

    @Test fun multiGenreSearchAndSignalAreCombined() {
        val f = Filters(query = searchTerms(".SCI-FI"), genres = setOf("series", "sports"), onlineOnly = true)
        assertTrue(f.matches(channel, false, emptySet(), online = true))
        assertFalse(f.matches(channel, false, emptySet()))
        assertFalse(f.copy(genres = setOf("sports")).matches(channel, false, emptySet(), online = true))
        val title = Show(1, 3, "Загадки планеты Земля")
        val film = f.copy(query = "земля загадки", guideOnly = true)
        assertTrue(film.matches(channel, false, emptySet(), title, true))
        assertFalse(film.matches(channel, false, emptySet(), null, true))
        assertTrue(Filters(query = "амедиа премиум").matches(channel.copy(id = "AmediaPremium.ru", name = "Amedia Premium"), false, emptySet()))
    }

    @Test fun validateManifestsAndMediaInsteadOfHttpStatus() {
        fun accepts(s: String) = s.toByteArray().let { ManifestProbe.identifiesVideo(it, it.size) }
        assertFalse(accepts(""))
        assertFalse(accepts("<html>Поток недоступен</html>"))
        assertFalse(accepts("#EXTM3U\n#EXTINF:-1,List"))
        assertTrue(accepts("\uFEFF#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=20000\nstream.m3u8"))
        assertTrue(accepts("#EXTM3U\n#EXT-X-TARGETDURATION:5\n"))
        assertTrue(accepts("<?xml version='1.0'?><MPD>"))
        assertTrue(ManifestProbe.identifiesVideo(ByteArray(564) { if (it % 188 == 0) 0x47 else 0 }, 564))
    }

    @Test fun hlsProbeFollowsVideoPlaylistAndRejectsNonMedia() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=20000\naudio.m3u8\n" +
            "#EXT-X-STREAM-INF:RESOLUTION=1280x720\nvideo/index.m3u8"
        assertEquals("video/index.m3u8", ManifestProbe.childPlaylistOrSegment(master))
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\n1.ts\n#EXTINF:5,\n2.ts\n#EXTINF:5,\n3.ts"
        assertEquals("2.ts", ManifestProbe.childPlaylistOrSegment(media))
        assertNull(ManifestProbe.childPlaylistOrSegment("#EXTM3U\n#EXT-X-TARGETDURATION:7"))
        assertFalse(ManifestProbe.isFragment("<html>Заглушка</html>".repeat(32).toByteArray()))
        assertTrue(ManifestProbe.isFragment(ByteArray(564) { if (it % 188 == 0) 0x47 else 0 }))
        assertTrue(ManifestProbe.isFragment(("1234moof" + "0".repeat(90)).toByteArray()))
    }

    @Test fun regionalStationsHaveTheirOwnBackupGroup() {
        val catalog = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream())
        val national = catalog.single { it.id == "Russia1.ru" }
        val samara = catalog.single { it.id == "Russia1.ru@local-samara" }
        assertTrue(samara.sources.all { "/vgtrk/samara/" in it.url })
        assertTrue(national.sources.none { "/vgtrk/samara/" in it.url })
        assertTrue("Самарская область" in samara.regions)
        assertEquals(listOf("UTC+4"), samara.zones)
    }
}

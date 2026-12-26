package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class SourceOptionsTest {
    @Test fun identicalServerAndQualityStayDistinctAndDoNotExposePrivateUrlParts() {
        val rows = sourceOptions(listOf(
            Source("https://login:secret@video.example/private/one.m3u8?token=abc",1080),
            Source("https://video.example/two.m3u8",1080),
            Source("https://video.example/dash.mpd",720,geo=true,intermittent=true),
            Source("bad link?token=abc")
        )) { Signal.UNKNOWN }
        assertEquals("video.example",rows[0].details)
        assertEquals("№ 1  ·  1080p  ·  HLS",rows[0].title)
        assertNotEquals(rows[0].title,rows[1].title)
        assertEquals("DASH",rows[2].format)
        assertTrue(rows[2].details.contains("Ограничения"))
        assertTrue(rows[2].details.contains("расписанию"))
        assertEquals("",rows[3].details)
        assertEquals("№ 4",rows[3].title)
    }

    @Test fun displayOrderKeepsTheActiveSourceAndTwoUsefulAlternativesWithoutRenumbering() {
        val sources = listOf("one", "one", "two", "three", "four").mapIndexed { i,host ->
            Source("https://$host.example/$i.m3u8",1080)
        }
        val options = sourceOptions(sources) { when (it) {
            sources[3] -> Signal.FAILED
            sources[4] -> Signal.VIDEO
            else -> Signal.UNKNOWN
        } }
        assertEquals(listOf(1,4,2),options.shortlist(1).map { it.index })
        assertEquals(listOf(0,1,2,3,4),options.map { it.index })
        assertEquals(3,options.shortlist(3).first().index)
        assertEquals(listOf(0),options.take(1).shortlist(0).map { it.index })
        assertEquals(listOf(1,0),options.take(2).shortlist(1).map { it.index })
    }
}

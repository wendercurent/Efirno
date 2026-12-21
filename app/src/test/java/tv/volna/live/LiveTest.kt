package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class LiveTest {
    @Test fun paddedLanguageTagsStillUseInstalledPacks() {
        assertEquals("en",captionLanguage(" ENG_us "))
        assertEquals("",captionLanguage(" und "))
    }

    @Test fun probePicksVideoWhenMasterOmitsResolution() {
        val master = """#EXTM3U
            |#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
            |audio.m3u8
            |#EXT-X-STREAM-INF:BANDWIDTH=800000,CODECS="avc1.42e01e,mp4a.40.2"
            |video.m3u8""".trimMargin()
        assertEquals("video.m3u8",ManifestProbe.childPlaylistOrSegment(master))
    }

    @Test fun anUnlabelledTrackNeedsAnExplicitLanguageButSpeechUsesItsModel() {
        assertEquals("",captionSource(null,"","und"))
        assertEquals("en",captionSource(null,"en","und"))
        assertEquals("de",captionSource(null,"de","eng"))
        assertEquals("ko",captionSource("ko","de","eng"))
        assertEquals("en",captionSource(null,"","eng"))
    }

    @Test fun slowTranslatorKeepsOneJobAndSkipsSupersededPartials() {
        val lines = CaptionLines()
        assertEquals("one",lines.offer("one",true))
        assertNull(lines.offer("one two",true))
        assertNull(lines.offer("one two three",true))
        assertEquals("one two three",lines.complete("один"))
        assertEquals("one two three\nодин",lines.text(true))
        assertNull(lines.complete("один два три"))
        assertEquals("один два три",lines.text(false))
        assertNull(lines.offer("one two three",true))
        assertEquals("new",lines.offer("new",true))
        assertEquals("new",lines.text(true))
    }

    @Test fun translatedTrackCannotOutliveItsCueOrBleedIntoTheNextOne() {
        val lines = CaptionLines()
        lines.offer("Old",false)
        lines.offer("Old movie",false)
        assertEquals("Old movie",lines.complete("Старый"))
        assertEquals("Old movie",lines.text(true))
        lines.offer("",false)
        assertNull(lines.complete("Старый фильм"))
        assertEquals("",lines.text(true))
    }

    @Test fun timeoutRetriesOnceButDoesNotLoopOrDelayABackup() {
        assertTrue(reconnect(true,false,false,true))
        assertFalse(reconnect(true,true,false,true))
        assertFalse(reconnect(false,false,true,true))
        assertFalse(reconnect(true,false,false,false))
        assertTrue(reconnect(true,false,true,false))
    }

    @Test fun probeStillChecksMirrorsOnTheSameHost() {
        val a = Source("https://a.tv/1")
        val b = Source("https://a.tv/2")
        val c = Source("https://b.tv/3")
        assertEquals(listOf(a,c,b),probeCandidates(listOf(a,b,c)))
        assertEquals(listOf(a,b),probeCandidates(listOf(a,b,a)))
    }

    @Test fun mapCannotPanOffScreenOrZoomOutPastFit() {
        val map = MapViewport()
        map.resize(900,600)
        map.pan(400f,300f)
        assertEquals(0f,map.dx,0f)
        map.zoomBy(2f)
        map.pan(10000f,-10000f)
        assertTrue(map.dx in 400f..450f)
        assertTrue(map.dy in -55f..-30f)
        map.zoomBy(0.1f)
        assertEquals(0f,map.dx,0f)
        assertEquals(0f,map.dy,0f)
    }

    @Test fun aPauseSeparatesTwoUtterancesThatStartWithTheSameWords() {
        val lines = CaptionLines()
        lines.offer("go",true)
        lines.offer("",false)
        lines.offer("go home",true)
        assertEquals("go home",lines.complete("иди"))
        assertEquals("go home",lines.text(true))
    }

    @Test fun fallbackUsesAnotherVideoRenditionAndARecentSegment() {
        val master = """#EXTM3U
            |#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=640x360
            |a.m3u8
            |#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
            |radio.m3u8
            |#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
            |b.m3u8""".trimMargin()
        assertEquals(listOf("a.m3u8","b.m3u8"),ManifestProbe.children(master))
        assertEquals(listOf("b.ts","c.ts"),ManifestProbe.children("#EXTM3U\na.ts\nb.ts\nc.ts"))
    }
}

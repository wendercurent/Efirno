package tv.volna.live

import java.io.File
import java.io.StringReader
import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Test

class CaptionAndKoreaTest {
    @Test fun subtitleLookRoundTripsAndKeepsTransparencyIndependent() {
        val look = CaptionLook(130,2,0xffe252,20,0x10243f,100,1)
        assertEquals(look,CaptionLook.decode(look.encode()))
        assertEquals(0xccffe252.toInt(),look.foregroundArgb)
        assertEquals(0x0010243f,look.backgroundArgb)
        assertEquals(0xcc000000.toInt(),look.edgeArgb)
        assertEquals(0xff000000.toInt(),CaptionLook().backgroundArgb)
        assertEquals(0xff000000.toInt(),CaptionLook(text=0x000000).foregroundArgb)
        assertEquals(0xffffffff.toInt(),CaptionLook(text=0x000000).edgeArgb)
    }

    @Test fun malformedOrMissingAppearanceUsesSystemDefaults() {
        assertNull(CaptionLook.decode(null))
        assertNull(CaptionLook.decode("100,broken"))
        assertNull(CaptionLook.decode("1100,0,16777215,0,0,0,0"))
        assertNull(CaptionLook.decode("100,0,16777215,100,0,0,0"))
        assertNull(CaptionLook.decode("100,9,16777215,0,0,0,0"))
    }

    @Test fun anEmptyTrackNeverConfirmsCC() {
        val signal = CaptionSignal()
        listOf(null,"", "    ", "\n\t","\u200B\uFEFF").forEach {
            signal.receive(CaptionSignal.readable(it))
            assertFalse(signal.confirmed)
        }
        signal.receive(CaptionSignal.readable("안녕하세요"))
        assertTrue(signal.confirmed)
        signal.receive(false)
        assertTrue(signal.confirmed)
        assertFalse(signal.displaying)
        signal.expire()
        assertFalse(signal.confirmed)
    }

    @Test fun aNewChannelOrTrackNeverInheritsOldCaptions() {
        val state = CaptionSignal()
        state.receive(true)
        state.receive(false)
        state.receive(true)
        state.expire()
        assertTrue(state.confirmed && state.displaying)
        state.clear()
        assertFalse(state.confirmed || state.displaying)
    }

    @Test fun languageTagsAndRealSubtitlesBeatPlaceholders() {
        assertEquals("ko", captionLanguage("kor-KR"))
        assertEquals("en", captionLanguage("EN_us"))
        assertEquals("ru", captionLanguage("rus"))
        assertEquals("", captionLanguage("und"))
        assertTrue(captionRank("ko","ru",false) < captionRank("","ru",true))
        assertTrue(captionRank("ru","ru",true) < captionRank("ko","ru",false))
    }

    private val now = 1797422400000L
    private fun channel(id: String) = Channel(id,id.substringBefore("."),"","KR",emptyList(),emptyList(),
        emptyList(),false,listOf(Source("https://example.org/test.m3u8")))

    @Test fun intactKoreanMatchesTheCorrectChannelAndKeepsQuestions() {
        val pairs = mapOf("BTN불교TV" to "BTNTV.kr","CJ 온스타일" to "CJOnStyle.kr",
            "CJ 온스타일플러스" to "CJOnStylePlus.kr", "EBS Kids" to "EBSKids.kr",
            "EBS+1" to "EBSPlus1.kr","EBS플러스2" to "EBSPlus2.kr")
        val channels = pairs.values.map(::channel)
        val xml = buildString {
            append("<tv><channel id=\"x\"><display-name>GOLF & PBA</display-name></channel>")
            for ((i,pair) in pairs.entries.withIndex()) {
                append("<channel id=\"$i\"><display-name>${pair.key}</display-name></channel>")
                append("""<programme channel="$i" start="20261216150000 +0300" stop="20261216153000 +0300">""")
                append("<title>한국기행 $i &amp; 오늘은?</title></programme>")
            }
            append("</tv>")
        }
        val schedule = Guide.parse(xml.byteInputStream(),channels,now)
        for ((i,id) in pairs.values.withIndex()) {
            assertEquals("한국기행 $i & 오늘은?",schedule.current(id,now)?.title)
        }
    }

    @Test fun malformedTitleNeverReachesGuideOrSearch() {
        assertFalse(KoreanGuide.readable("湲?媛?寃쎈???"))
        assertFalse(KoreanGuide.readable("???? ???"))
        assertFalse(KoreanGuide.readable("No Data"))
        assertFalse(KoreanGuide.readable("한\uFFFD글"))
        assertTrue(KoreanGuide.readable("무엇이 문제일까?"))
        val xml = """<tv><channel id="EBSKids.kr"/>
            <programme channel="EBSKids.kr" start="20261216150000 +0300" stop="20261216153000 +0300">
            <title>湲?媛?寃쎈???</title></programme></tv>"""
        assertTrue(Guide.parse(xml.byteInputStream(),listOf(channel("EBSKids.kr")),now).shows.isEmpty())
    }

    @Test fun ampersandRepairSpansBufferBoundaryWithoutChangingEntities() {
        val prefix = "A".repeat(8191)
        val input = prefix + "& B &amp; C &#38; 가"
        val output = KoreanGuide.XmlReader(StringReader(input)).readText()
        assertEquals(prefix + "&amp; B &amp; C &#38; 가",output)
    }

    @Test fun capturedProviderFilesWhenAvailable() {
        val folder = System.getenv("EFIRNO_KR_FIXTURES")?.let(::File) ?: return
        val kr = CatalogFile.read(File("src/main/assets/catalog.bin").inputStream()).filter { it.country == "KR" }
        val time = System.currentTimeMillis()
        var schedule = Schedule()
        for (name in listOf("krshare.gz","krwan.gz")) {
            val parsed = GZIPInputStream(File(folder,name).inputStream().buffered()).use { Guide.parse(it,kr,time) }
            schedule = Guide.supplement(schedule,parsed)
        }
        val live = schedule.shows.keys.filter { schedule.current(it,time) != null }
        println("KR matched ${live.size} of ${kr.size} at $time")
        for (id in listOf("BTNTV.kr","CJOnStylePlus.kr","EBSPlus1.kr","EBSKids.kr")) {
            val title = schedule.current(id,time)?.title
            println("$id  $title")
            assertNotNull(id,title)
            assertFalse("??" in title!!)
        }
    }
}

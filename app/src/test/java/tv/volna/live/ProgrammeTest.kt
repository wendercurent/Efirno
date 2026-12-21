package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class ProgrammeTest {
    private val cnn = Channel("CNN.us","CNN","","US",listOf("news"),emptyList(),emptyList(),false,listOf(Source("https://example.org/cnn.m3u8")))
    private fun parse(body: String, channels: List<Channel> = listOf(cnn)) =
        Guide.parse("<tv>$body</tv>".byteInputStream(),channels,1797422400000L)
    private fun entry(id: String, fields: String) =
        """<programme channel="$id" start="20261216150000 +0300" stop="20261216160000 +0300">$fields</programme>"""

    @Test fun regionalSuffixMatchesHdWithoutMixingTimeShifts() {
        val listing = parse("""<channel id="CNN.HD.us2"/><channel id="CNN.Pacific.HD.us2"/>""" +
            entry("CNN.Pacific.HD.us2","<title>Wrong zone</title>") + entry("CNN.HD.us2","<title>News</title>"))
        assertEquals("News",listing.current(cnn.id,1797422400000L)?.title)
    }

    @Test fun preferNativeRussianOverUnnecessaryMachineTranslation() {
        val show = parse("""<channel id="CNN.us"/>""" + entry(cnn.id,
            """<title lang="en">Evening</title><title lang="ru">Вечер</title><desc lang="en">News</desc><desc lang="ru">Новости</desc>"""))
        assertEquals("Вечер",show.shows[cnn.id]?.first()?.title)
        assertEquals("Новости",show.shows[cnn.id]?.first()?.description)
    }

    @Test fun identicalSlotsCanSupplyMissingDetailsButNeverReplacePrimaryTimes() {
        val primary = Schedule(mapOf("x" to listOf(Show(1,10,"News"),Show(10,12,"Film"))))
        val other = Schedule(mapOf("x" to listOf(Show(1,10,"NEWS HD",description="Wrong"),
            Show(10,12,"Film",description="A long journey"),Show(12,14,"Next"))))
        val result = Guide.supplement(primary,other)
        assertEquals("",result.current("x",5)?.description)
        assertEquals("A long journey",result.current("x",10)?.description)
        assertEquals("Next",result.current("x",12)?.title)
    }

    @Test fun guideCanSearchForAnEpisode() {
        val show = parse("""<channel id="CNN.us"/>""" + entry(cnn.id,
            """<title>Stories</title><sub-title>The return</sub-title><category>Documentary</category>"""))
        assertNotNull(show.match(cnn.id,"return",1797422400000L))
    }

    @Test fun missingPacksFollowActualListingsAndIgnoreIrrelevantLanguages() {
        val listing = Schedule(mapOf(cnn.id to listOf(Show(1,10,"News",description="Heute",language="en",descriptionLanguage="de")),
            "Other.fr" to listOf(Show(1,10,"Voix",language="fr"))))
        val report = guideReport(listOf(cnn,cnn.copy(id="extra.us"),cnn.copy(id="Other.fr",country="FR"),
            cnn.copy(id="hidden.us",restricted=true)),listing,"US",5,"","ru",setOf("en"))
        assertEquals(2,report.total)
        assertEquals(1,report.current)
        assertEquals(setOf("ru","de"),report.missing)
        assertTrue(guideReport(listOf(cnn),listing,"US",5,"","",setOf("en")).missing.isEmpty())
        assertTrue(guideReport(listOf(cnn),listing,"US",5,"ru","ru",setOf("en")).missing.isEmpty())
    }
}

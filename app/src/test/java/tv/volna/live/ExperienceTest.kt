package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class ExperienceTest {
    private fun channel(id: String, genre: String, hidden: Boolean = false) =
        Channel(id,id,id,"GB",listOf(genre),emptyList(),emptyList(),hidden,listOf(Source("https://tv.example/$id.m3u8")))

    @Test fun recommendationsFollowInterestsAndIgnoreEmptyOrLockedChannels() {
        val sport = channel("a","sports")
        val film = channel("b","movies")
        val news = channel("c","news")
        val hidden = channel("d","movies",true)
        val missing = channel("e","movies")
        val all = listOf(news,sport,hidden,film,missing)
        val schedule = Schedule(all.take(4).associate { it.id to listOf(Show(1,100,it.id)) })
        val result = picks(all,schedule,50,setOf("b","d","e"),listOf("a"),all.associateBy { it.id })
        assertEquals(listOf("b","a"),result.map { it.id })
        assertTrue(picks(all,schedule,101,setOf("a"),emptyList(),emptyMap()).isEmpty())
    }

    @Test fun unknownAudioNeedsEvidenceAndMusicOrATieShouldNotSwitchLanguage() {
        assertNull(bestSpeech(listOf(VoiceScore("ru",1,.99),VoiceScore("en",0,0.0))))
        assertNull(bestSpeech(listOf(VoiceScore("en",7,.88),VoiceScore("ru",9,.86))))
        assertEquals("en",bestSpeech(listOf(VoiceScore("en",7,.93),VoiceScore("ru",6,.34))))
        assertNull(bestSpeech(listOf(VoiceScore("ko",5,.97))))
        // One six-second English sample produced seven Russian guesses but ten English words.
        assertEquals("en",bestSpeech(listOf(VoiceScore("ru",7,.764),VoiceScore("en",10,.819))))
        assertNull(bestSpeech(listOf(VoiceScore("en",4,.82),VoiceScore("ru",5,.77))))
        assertNull(bestSpeech(listOf(VoiceScore("en",9,.78),VoiceScore("ru",5,.71))))
    }

    @Test fun growingCaptionsBecomeOneEntryAndTranslationsUpdateIt() {
        val log = CaptionLog(2)
        log.record("The","",true,500)
        log.record("The weather","",true,900)
        log.record("The weather","Погода",true,1200)
        assertEquals(1,log.rows.size)
        assertEquals("Погода",log.rows.first().translation)
        log.record("Another line","",false,2000)
        log.record("New","",false,3000)
        assertEquals(listOf("New","Another line"),log.rows.map { it.original })
        log.clear()
        assertTrue(log.rows.isEmpty())
    }

    @Test fun smartBufferHonoursManualChoicesAndLearnsFromStalls() {
        assertEquals(BufferMode.FAST,bufferPlan(BufferMode.FAST,4,0,true))
        assertEquals(BufferMode.SAFE,bufferPlan(BufferMode.AUTO,4,0,false))
        assertEquals(BufferMode.AUTO,bufferPlan(BufferMode.AUTO,2,0,false))
        assertEquals(BufferMode.SAFE,bufferPlan(BufferMode.AUTO,2,2,false))
        assertEquals(BufferMode.FAST,bufferPlan(BufferMode.AUTO,0,0,false))
        assertEquals(BufferMode.AUTO,bufferPlan(BufferMode.AUTO,0,0,true))
    }

    @Test fun favoritesCheckIsOrderedDeduplicatedAndIndependentOfCurrentCountry() {
        val first = channel("a","news")
        val next = channel("b","music").copy(country="DE")
        val map = listOf(first,next,channel("x","news",true)).associateBy { it.id }
        assertEquals(listOf(next,first),publicFavourites(listOf("b","x","b","deleted"),setOf("a","b","x","deleted"),map))
    }

    @Test fun explicitlyNamedLanguagesOverrideRegionalGuesses() {
        assertEquals("ko",guideLanguage("kor","US",""))
        assertEquals("en",guideLanguage("ko","KR","en"))
        assertEquals("fr",guideLanguage("","FR",""))
        assertEquals("ru",guideLanguage("","US","","Сегодня вечером"))
        assertEquals("",guideLanguage("und","XX","","123"))
    }
}

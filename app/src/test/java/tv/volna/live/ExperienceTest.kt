package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class ExperienceTest {
    @Test fun channelCardsUseNaturalSourceCounts() {
        assertEquals("1 источник", Labels.sourceCount(1, false))
        assertEquals("4 источника", Labels.sourceCount(4, false))
        assertEquals("11 источников", Labels.sourceCount(11, false))
        assertEquals("14 источников", Labels.sourceCount(14, false))
        assertEquals("21 источник", Labels.sourceCount(21, false))
        assertEquals("32 источника", Labels.sourceCount(32, false))
        assertEquals("1 source", Labels.sourceCount(1, true))
        assertEquals("21 sources", Labels.sourceCount(21, true))
    }

    private fun channel(id: String, genre: String, hidden: Boolean = false) =
        Channel(id,id,id,"GB",listOf(genre),emptyList(),emptyList(),hidden,listOf(Source("https://tv.example/$id.m3u8")))

    @Test fun bannerSkipsBreaksButKeepsGuideAndFallbackWhenAllAreOffAir() {
        val pause = channel("a","news")
        val film = channel("b","movies")
        val other = channel("c","music")
        val guide = Schedule(mapOf("a" to listOf(Show(1,10,"Перерыв в вещании")),
            "b" to listOf(Show(1,10,"Фильм")), "c" to listOf(Show(1,10,"OFF AIR"))))
        assertEquals(listOf(film),guide.featuredChannels(listOf(pause,film,other,film),5))
        assertEquals("Перерыв в вещании",guide.current("a",5)?.title)
        assertEquals(listOf(pause,other),guide.featuredChannels(listOf(pause,other),5))
        assertEquals(listOf(pause,film),guide.featuredChannels(listOf(pause,film),11))
    }

    @Test fun indexPreservesFullScopeAndOrderingWithoutLeakingPrivateChannelsIntoWorld() {
        val a = channel("first","news")
        val b = channel("second","news").copy(country="DE")
        val c = channel("locked","news",true)
        val personal = channel(PERSONAL+"music","music")
        val all = listOf(a,b,c,personal)
        val catalog = ChannelIndex(all)
        assertSame(all,catalog.forCountry(""))
        assertEquals(listOf(a,c,personal),catalog.forCountry("GB"))
        assertTrue(catalog.forCountry("RU").isEmpty())
        assertEquals(listOf(CountryChoice("DE",1),CountryChoice("GB",1)),catalog.countries)
        assertSame(b,catalog.byId[b.id])
        assertTrue(catalog.hasPersonal)
    }

    @Test fun lazyChannelAndProgrammeSearchRespectAliasesAndTranslationChanges() {
        val c = channel("scifi.ru","movies").copy(name="Sci-Fi",aliases="Ёжик",regions=listOf("Самара"))
        assertTrue(matchesTerms(c.searchKey,"ежик фантастика самара"))
        assertEquals("tv 2026 мир",searchTerms("  TV… 2026 / МИР!"))
        assertEquals("東京 𐐨",searchTerms("東京 / 𐐀"))
        val show = Show(1,2,"Original")
        assertEquals("original",show.key)
        show.translation = "Перевод"
        assertEquals("original перевод",show.key)
        show.translation = ""
        assertEquals("original",show.key)
    }

    @Test fun worldRowRanksVisibleChannelsAcrossCountriesAndExcludesHome() {
        fun station(code:String,id:String)=channel(id,"news").copy(country=code)
        val rows=listOf(station("US","a"),station("IT","b"),station("DE","c"),station("US","d"),
            station("DE","e").copy(restricted=true),station("ZZ","f"),station("","g"),
            station("IT",PERSONAL+"imported"))
        val ranked=worldCountries(rows)
        assertEquals(listOf(CountryChoice("US",2),CountryChoice("DE",1),CountryChoice("IT",1)),ranked)
        assertEquals(ranked.drop(1),ranked.highlights("US"))
        assertEquals(ranked,ranked.highlights(""))
        assertEquals(ranked,worldCountries(rows.reversed()))
        assertTrue(worldCountries(rows.take(1)).highlights("US").isEmpty())
        val many=(1..12).map { CountryChoice("country$it",13-it) }
        assertEquals(many.drop(1).take(8),many.highlights("country1"))
    }

    @Test fun channelTotalsUseCorrectWordForms() {
        assertEquals("621 канал",Labels.channelCount(621,false))
        assertEquals("332 канала",Labels.channelCount(332,false))
        assertEquals("111 каналов",Labels.channelCount(111,false))
        assertEquals("1 channel",Labels.channelCount(1,true))
        assertEquals("2500 channels",Labels.channelCount(2500,true))
    }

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

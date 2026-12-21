package tv.volna.live

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReliabilityTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = Source("https://a.tv/live.m3u8")
    private val b = Source("https://b.tv/alt.m3u8")
    private val channel = Channel("BBCOne.uk","BBC One","","UK",listOf("news"),emptyList(),emptyList(),false,listOf(a,b))

    @Test fun recentVideoBeatsAnOldSuccessAndFreshProbeBeatsAnUntestedAddress() {
        for (verified in listOf(Signal.VIDEO,Signal.RESPONDS)) {
            assertEquals(1,preferredSource(channel,emptySet(),a.url,0,{ if (it==a) 0 else 2 }) {
                if (it==a) Signal.UNKNOWN else verified
            })
        }
        assertEquals(0,preferredSource(channel,emptySet(),a.url,0,{ if (it==a) 0 else 2 }) { Signal.RESPONDS })
    }

    @Test fun sparseTranslationSkipsUnseenDescriptionsAndOtherCountries() {
        val live = Show(100,200,"Today")
        val later = Show(300,400,"Film")
        assertTrue(wantsTranslation(live,false,true,false,120,0))
        assertFalse(wantsTranslation(live,true,true,false,120,0))
        assertFalse(wantsTranslation(live,false,false,false,120,0))
        assertFalse(wantsTranslation(later,false,true,false,120,0))
        assertTrue(wantsTranslation(later,false,true,false,120,360))
        assertTrue(wantsTranslation(later,true,false,true,120,0))
        assertFalse(wantsTranslation(live,true,true,true,260,0))
    }

    @Test fun parsedGuideCacheInvalidatesOnLanguageCatalogueAndProviderChanges() {
        val f = folder.newFile("guide-UK.xml.gz").apply { writeText("old") }
        val value = Show(1,95000000L,"A","https://pic.tv/1","B","en","en","S2","Film").apply { translation = "volatile" }
        var parses = 0
        fun get(now:Long=10, lang:String="ru", channels:List<Channel> = listOf(channel)): Schedule =
            GuideCache.read(f,channels,now,lang) {
                parses++
                Schedule(mapOf(channel.id to listOf(Show(1,11,"Old"),value)))
            }
        get()
        val restored = get(20).shows.getValue(channel.id).single()
        assertEquals(value,restored)
        assertEquals("",restored.translation)
        assertEquals(1,parses)
        get(lang="en")
        get(lang="en",channels=listOf(channel.copy(name="BBC")))
        assertEquals(3,parses)
        f.writeText("longer")
        get(lang="en",channels=listOf(channel.copy(name="BBC")))
        assertEquals(4,parses)
        GuideCache.sidecar(f).writeText("damaged")
        get(lang="en",channels=listOf(channel.copy(name="BBC")))
        assertEquals(5,parses)
        get(7*3600000L,lang="en",channels=listOf(channel.copy(name="BBC")))
        assertEquals(6,parses)
    }

    @Test fun backgroundIndexDoesNotReplaceNewerData() {
        val file = folder.newFile("live.xml.gz").apply { writeText("original") }
        val schedule = Schedule(mapOf(channel.id to listOf(Show(0,100,"News"))))
        val writes = mutableListOf<Runnable>()
        assertSame(schedule, GuideCache.read(file,listOf(channel),1,"ru",java.util.concurrent.Executor { writes.add(it) }) { schedule })
        assertFalse(GuideCache.sidecar(file).exists())
        file.writeText("a replacement")
        writes.single().run()
        assertFalse(GuideCache.sidecar(file).exists())
    }

    @Test fun mediaTypeSupportsRedirectorsWithNoFileExtension() {
        assertEquals("application/x-mpegURL",liveMime("https://live.test/play?channel=1&type=m3u8&quality=auto"))
        assertEquals("application/dash+xml",liveMime("https://live.test/video.mpd?ch=7"))
        assertNull(liveMime("https://live.test/video.ts?next=/a.m3u8"))
    }

    @Test fun noFalseFailureForUntestedBackupAndNoOverwritingActualPlayback() {
        assertEquals(Signal.UNKNOWN,channelSignal(listOf(Signal.FAILED,Signal.UNKNOWN),false))
        assertEquals(Signal.FAILED,channelSignal(listOf(Signal.FAILED,Signal.FAILED),false))
        assertEquals(Signal.CHECKING,channelSignal(listOf(Signal.UNKNOWN,Signal.FAILED),true))
        assertEquals(Signal.VIDEO,channelSignal(listOf(Signal.FAILED,Signal.VIDEO),true))
    }
}

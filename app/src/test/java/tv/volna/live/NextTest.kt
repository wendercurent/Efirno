package tv.volna.live

import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature

class NextTest {
    @Test fun onlyAcceptAuthenticCatalogAndRejectRollback() {
        val pair=KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val bytes="example".toByteArray()
        val message="Efirno.3 345 7 ${catalogHash(bytes)}"
        val proof=Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(message.toByteArray()); sign() }
        fun check(text:String, min:Long) = signedIndex(text,proof,pair.public,min)
        assertTrue(check(message,344).matches(bytes))
        assertFalse(check(message,345).matches("changed".toByteArray()))
        assertTrue(runCatching { check(message,346) }.isFailure)
        assertTrue(runCatching { check(message.replace("345","347"),344) }.isFailure)
    }

    @Test fun weakProbeIsNotPersonalEvidenceAndOldVideoExpires() {
        assertFalse(PlaybackRecord().confirmed(1000))
        val r=PlaybackRecord().started(1000,3500,720)
        assertTrue(r.confirmed(1001))
        assertFalse(r.confirmed(1000+8L*86400000))
        assertFalse(r.reliable(1001))
        assertTrue(r.started(1100,2400,720).started(1200,3100,720).reliable(1300))
        assertFalse(r.failed(1100).confirmed(1200))
    }

    @Test fun gridClipsEdgesAndSkipsGaps() {
        val row=listOf(Show(10,30,"First"),Show(50,90,"Last"),Show(90,95,"After"))
        assertEquals(listOf(0 to 10,30 to 50),slots(row,20,70).map { it.from.toInt() to it.until.toInt() })
        assertTrue(slots(row,30,50).isEmpty())
    }

    @Test fun deviceLimitsAndManualQualityAreIndependent() {
        assertEquals(Power.LIGHT,powerPlan("auto",1800,4,false))
        assertEquals(Power.FULL,powerPlan("full",1800,4,false))
        assertEquals(Power.LIGHT,powerPlan("auto",8000,8,true))
        assertEquals(Power.BALANCED,powerPlan("auto",4000,4,false))
    }

    @Test fun importedPlaylistsAreLocalAndCannotOpenPrivateHostsOrRestrictedFeeds() {
        val result=personalM3u("""#EXTM3U
#EXTINF:-1 tvg-id="Public" group-title="News",Daily
https://tv.example/news.m3u8
#EXTINF:-1 tvg-id="Public",Daily
https://tv.example/backup.m3u8
#EXTINF:-1 tvg-id="Public",Daily
https://tv.example/news.m3u8
#EXTINF:-1 group-title="XXX",Private
https://tv.example/hidden.m3u8
#EXTINF:-1,Internal
http://127.0.0.1/test
#EXTINF:-1,Local
file:///home/video""".reader(),emptyList())
        assertEquals(2,result.size)
        assertTrue(result.last().restricted)
        assertEquals(2,result.first().sources.size)
        assertEquals("Public",personalGuideId(result.first().id))
    }

    @Test fun recommendationsDistinguishServerAndFormatErrors() {
        assertEquals(Advice.ACCESS,advice(403,2004))
        assertEquals(Advice.UPDATE,advice(404,2004))
        assertEquals(Advice.FORMAT,advice(0,4003))
        assertEquals(Advice.RETRY,advice(503,2004))
    }

    @Test fun personalXmltvMatchesTvgIdEvenWithoutChannelBlock() {
        val c = personalM3u("""#EXTM3U
#EXTINF:-1 tvg-id="fast",TV
https://tv.example/news.m3u8""".reader(),emptyList()).single()
        val xml="""<tv><programme channel="fast" start="20260101001000 +0000" stop="20260101013000 +0000"><title>Night news</title></programme></tv>"""
        val schedule=Guide.parse(xml.byteInputStream(),listOf(c),1767225600000L,preferred="en")
        assertEquals("Night news",schedule.shows[c.id]!!.single().title)
        assertTrue(Guide.parse(xml.byteInputStream(),listOf(c.copy(restricted=true)),1767225600000L,preferred="en").shows.isEmpty())
    }

    @Test fun renamedKnownRestrictedAddressStaysLocked() {
        val restricted=Channel("Private.ru","Private","","RU",listOf("xxx"),emptyList(),emptyList(),true,listOf(Source("https://tv.example/channel")))
        val c=personalM3u("""#EXTINF:-1,Other
https://tv.example/channel?x=3
#EXTINF:-1 tvg-id="Private.ru@HD",Other
https://tv.example/new""".reader(),listOf(restricted))
        assertEquals(2,c.size)
        assertTrue(c.all { it.restricted })
    }

    @Test fun testRecordCannotBecomeReliableAfterOneRepeatOrAcrossExpiredWindow() {
        val r=PlaybackRecord().started(100,3000,720).started(120,4000,720)
        assertEquals(r,PlaybackRecord.decode(r.encode()))
        assertFalse(r.reliable(130))
        assertFalse(r.started(9*86400000L,3000,720).reliable(9*86400000L+1))
    }

    @Test fun rejectedMetadataCannotReplaceBundledChannels() {
        val m=java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(
            java.io.File("src/main/assets/catalog.pub").readBytes()))
        val fake="Efirno.3 9999999999 123 "+"f".repeat(64)
        assertTrue(runCatching { signedIndex(fake,ByteArray(384),m,0L) }.isFailure)
    }
}

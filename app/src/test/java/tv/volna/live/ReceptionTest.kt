package tv.volna.live

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ReceptionTest {
    @Test fun classificationDoesNotReadMusicRatingsOrOpaqueQueryTokensAsChannelLabels() {
        assertFalse(Importer.sensitiveStream("Stingray Pop Adult","https://a.tv/radio?signature=ZXXXxx"))
        assertFalse(Importer.sensitiveStream("ProSieben Maxx","https://a.tv/pro7maxxX/index.m3u8"))
        assertFalse(Importer.explicit("Adult Swim"))
        assertFalse(Importer.explicit("Adult Contemporary Music"))
        assertTrue(Importer.explicit("Music TV 18+"))
        assertTrue(Importer.explicit("Adult Swim 18+"))
        assertTrue(Importer.explicit("Music erotica"))
        assertTrue(Importer.sensitiveStream("Music","https://tv.example/xxx/live.m3u8"))
        assertTrue(Importer.explicit("NSFW"))
    }

    @Test fun separateRegionalFeeds() {
        assertEquals("WDRFernsehen.de@Bonn",Importer.kodiId("WDRFernsehen.de","WDR Bonn HD"))
        assertNull(Importer.kodiId("WDRFernsehen.de","WDR Unknown HD"))
        assertNull(Importer.kodiId("France24.fr","France 24"))
    }

    @Test fun rememberedFailuresAndLiveProbe() {
        val c = Channel("1","TV","","FR",listOf("music"),emptyList(),emptyList(),false,
            listOf(Source("https://a.tv/index.m3u8"),Source("https://b.tv/index.m3u8")))
        assertEquals(1,preferredSource(c,emptySet(),c.sources[0].url,0,{ if (it == c.sources[0]) 4 else 2 }) { Signal.VIDEO })
        assertEquals(0,preferredSource(c,emptySet(),null,0,{ if (it == c.sources[0]) 4 else 0 }) {
            if (it == c.sources[1]) Signal.FAILED else Signal.RESPONDS
        })
        assertTrue(retryableStatus(503))
        assertTrue(retryableStatus(429))
        assertFalse(retryableStatus(403))
        assertFalse(retryableStatus(404))
        for (m in BufferMode.values()) assertTrue(m.start <= m.resume && m.resume < m.min && m.min < m.max)
    }

    @Test fun translatedGuideStaysSearchableInBothLanguages() {
        val show = Show(1,100,"The last train")
        val guide = Schedule(mapOf("ch" to listOf(show)))
        show.translation = "Последний поезд"
        assertSame(show,guide.match("ch","поезд",5))
        assertSame(show,guide.match("ch","train",5))
        show.translation = ""
        assertNull(guide.match("ch","поезд",5))
        assertEquals(show.title,show.displayTitle)
    }

    @Test fun resamplingPreservesTimingAndAveragesStereoAcrossBufferBoundaries() {
        val narrow = Mono16(16000,1,8000)
        assertEquals(8000,narrow.convert(ByteBuffer.allocate(32000)).size)
        for (rate in listOf(8000,16000,22050,44100,48000)) {
            val mono = Mono16(rate,2)
            var remaining = rate
            var total = 0
            while (remaining > 0) {
                val n = minOf(remaining,137)
                val data = ByteBuffer.allocate(n*4).order(ByteOrder.LITTLE_ENDIAN)
                repeat(n) { data.putShort(1300); data.putShort(-300) }
                data.flip()
                val out = mono.convert(data)
                total += out.size
                assertTrue(out.all { it.toInt() == 500 })
                remaining -= n
            }
            assertEquals(16000,total)
        }
    }

    @Test fun onlyVerifiedBoundedArchivesCanBeInstalled() {
        val root = java.nio.file.Files.createTempDirectory("speech").toFile()
        try {
            val zip = File(root,"pack.zip")
            fun archive(name: String): SpeechModel {
                ZipOutputStream(zip.outputStream()).use {
                    it.putNextEntry(ZipEntry("pack/$name"))
                    it.write(byteArrayOf(1,2))
                    it.closeEntry()
                }
                val sha = MessageDigest.getInstance("SHA-256").digest(zip.readBytes()).joinToString("") { "%02x".format(it) }
                return SpeechModel("pack","ru",zip.length(),2,sha)
            }
            fun unpack(m: SpeechModel, dir: String) = unpackModel(zip,File(root,dir),m) {}
            val spec = archive("am/final.mdl")
            unpack(spec,"good")
            assertEquals(2L,File(root,"good/am/final.mdl").length())
            assertThrows(IllegalArgumentException::class.java) { unpack(spec.copy(sha="fake"),"bad") }
            assertThrows(IllegalArgumentException::class.java) { unpack(spec.copy(expanded=1),"size") }
            assertThrows(IllegalArgumentException::class.java) { unpack(archive("../escape"),"escape-test") }
            assertFalse(File(root,"escape").exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun modelManifestIsDataOnlyAndMatchesDownloadedArchivesWhenAvailable() {
        val rows = File("src/main/assets/speech.tsv").readLines()
        assertTrue(rows.size >= 9)
        for (row in rows) {
            val (id,lang,bytes,expanded,sha) = row.split('\t')
            assertTrue(id.matches(Regex("[a-z0-9.-]+")))
            assertTrue(sha.matches(Regex("[a-f0-9]{64}")))
            val model = SpeechModel(id,lang,bytes.toLong(),expanded.toLong(),sha)
            assertTrue(model.url.startsWith("https://alphacephei.com/vosk/models/"))
            assertTrue(model.space > model.mb)
            val zip = File("../.tools/v22/$id.zip")
            if (!zip.exists()) continue
            val root = java.nio.file.Files.createTempDirectory("verified").toFile()
            try { unpackModel(zip,File(root,"stage"),model) {} } finally { root.deleteRecursively() }
        }
    }
}

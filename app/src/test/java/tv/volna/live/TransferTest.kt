package tv.volna.live

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferTest {
    @get:Rule val folder = TemporaryFolder()
    private val data = "example data".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val model = SpeechModel("vosk-model-small-ru-0.22","ru",data.size.toLong(),90,digest)

    private class Response(address: String, val body: ByteArray, val code: Int = 200, val range: String? = null) :
        HttpURLConnection(URL(address)) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = body.inputStream()
        override fun getHeaderField(name: String) = if (name == "Content-Range") range else null
    }

    @Test fun resumesTruncatedResponseViaSecondHostAndVerifiesBytes() {
        val file = folder.newFile()
        val calls = mutableListOf<Response>()
        val observed = mutableListOf<TransferStatus>()
        ModelTransfer { url ->
            val response = if (calls.isEmpty()) Response(url,data.copyOf(5))
                else Response(url,data.copyOfRange(5,data.size),206,"bytes 5-11/12")
            calls.add(response)
            response
        }.download(model,file,{},observed::add)
        assertEquals(listOf("alphacephei.com","github.com"),calls.map { it.url.host })
        assertEquals("bytes=5-",calls[1].getRequestProperty("Range"))
        assertArrayEquals(data,file.readBytes())
        assertEquals(listOf(41,100),observed.mapNotNull { it.percent })
    }

    @Test fun serverMayIgnoreRangeOrReturnWrongArchive() {
        val file = folder.newFile()
        var count = 0
        ModelTransfer { url ->
            Response(url,when (++count) {
                1 -> data.copyOf(4)
                2 -> ByteArray(data.size)
                else -> data
            })
        }.download(model,file,{},{})
        assertEquals(3,count)
        assertArrayEquals(data,file.readBytes())
        assertEquals(0L,responseOffset(200,null,8,12))
        for (invalid in listOf(null,"bytes 4-11/12","bytes 5-12/12","bytes 5-10/13","bytes 5-3/12"))
            assertThrows(DownloadIssue::class.java) { responseOffset(206,invalid,5,12) }
    }

    @Test fun cancelStopsBeforeBackupAndAllHostFailuresAreReported() {
        val file = folder.newFile()
        var count = 0
        val job = ModelTransfer { count++; throw UnknownHostException() }
        assertThrows(InterruptedIOException::class.java) {
            job.download(model,file,{ if (count > 0) throw InterruptedIOException() },{})
        }
        assertEquals(1,count)
        val failure = assertThrows(DownloadIssue::class.java) { job.download(model,file,{},{}) }
        for (label in listOf("Vosk","GitHub","Hugging Face","DNS")) assertTrue(failure.reason.contains(label))
        assertTrue(transferReason(SSLHandshakeException("")).contains("TLS"))
    }

    @Test fun localZipIsBoundedAndVerifiedRegardlessOfName() {
        val file = folder.newFile("renamed.zip")
        assertThrows(DownloadIssue::class.java) { copyArchive(data.inputStream(),file,0,4,{},{}) }
        copyArchive(data.inputStream(),file,0,model.bytes,{},{})
        verifyArchive(file,model) {}
        file.writeBytes(ByteArray(data.size))
        assertThrows(IllegalArgumentException::class.java) { verifyArchive(file,model) {} }
    }

    @Test fun progressUsesKnownBytesOnly() {
        assertNull(TransferStatus.bytes("A",19,-1).percent)
        assertFalse(TransferStatus.bytes("A",19,-1).text.contains("%"))
        assertEquals(25,TransferStatus.bytes("A",1000000,4000000).percent)
        val values = mutableListOf<TransferStatus>()
        val meter = ByteMeter("Guide",10000,values::add)
        for (bytes in 1..10000) meter.update(bytes)
        assertEquals((0..100).toList(),values.map { it.percent })
    }

    @Test fun allManifestEntriesUseKnownHttpsArchives() {
        val models = File("src/main/assets/speech.tsv").readLines().map { row ->
            val (id,language,size,unpacked,sha) = row.split('\t')
            SpeechModel(id,language,size.toLong(),unpacked.toLong(),sha)
        }
        assertEquals(9,models.size)
        assertEquals(8,models.count { it.mirrors().size > 1 })
        for (m in models) for (mirror in m.mirrors()) {
            val url = URL(mirror.address)
            assertEquals("https",url.protocol)
            assertTrue(url.path.endsWith("/" + m.id + ".zip"))
            assertTrue(url.host in setOf("alphacephei.com","github.com","huggingface.co"))
        }
    }
}

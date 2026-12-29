package tv.volna.live

import java.io.*
import java.util.concurrent.Executor
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** A short-lived, disposable index of the parsed XMLTV file. Never cache machine translations here. */
internal object GuideCache {
    private const val VERSION = 3
    fun sidecar(xml: File) = File(xml.parentFile,xml.name + ".idx")

    fun read(xml: File, local: List<Channel>, now: Long, preferred: String,
             indexWriter: Executor? = null, parse: () -> Schedule): Schedule {
        val file = sidecar(xml)
        val stamp = xml.lastModified()
        val length = xml.length()
        val fingerprint = local.fold(1L) { hash, c ->
            val metadata = (((hash * 31 + c.id.hashCode()) * 31 + c.name.hashCode()) * 31 + c.aliases.hashCode()) * 31 + c.restricted.hashCode()
            // A station can keep its catalogue ID during a switch to another platform feed.
            c.sources.fold(metadata) { h, source -> h * 31 + source.url.hashCode() }
        }
        if (file.isFile) try {
            return DataInputStream(GZIPInputStream(file.inputStream(),32768).buffered(65536)).use { input ->
                require(input.readInt() == VERSION && input.readLong() == stamp && input.readLong() == length)
                require(input.readLong() == fingerprint && input.readUTF() == preferred)
                require(now - input.readLong() in 0 until 3600000L)
                val allowed = local.filterNot { it.restricted }.mapTo(hashSetOf()) { it.id }
                val shows = mutableMapOf<String,List<Show>>()
                var remaining = 60000
                repeat(input.readInt().also { require(it in 1..allowed.size) }) {
                    val id = input.readUTF()
                    require(allowed.remove(id))
                    val rows = mutableListOf<Show>()
                    repeat(input.readInt().also { require(it in 0..minOf(remaining,1440)) }) {
                        remaining--
                        val start = input.readLong()
                        val end = input.readLong()
                        val s = Show(start,end,input.readUTF(),input.readUTF(),input.readUTF(),
                            input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF())
                        if (end > now) rows.add(s)
                    }
                    if (rows.isNotEmpty()) shows[id] = rows
                }
                check(input.read() == -1)
                Schedule(shows)
            }
        } catch (_: Exception) {
            // Recover from an interrupted write, changed language or replaced catalogue.
        }
        val schedule = parse()
        if (schedule.shows.isEmpty() || Thread.currentThread().isInterrupted) return schedule
        val writeIndex = Runnable {
            if (!Thread.currentThread().isInterrupted && xml.lastModified() == stamp && xml.length() == length)
                persist(xml,file,stamp,length,fingerprint,preferred,now,schedule)
        }
        if (indexWriter == null) writeIndex.run() else try {
            indexWriter.execute(writeIndex)
        } catch (_: java.util.concurrent.RejectedExecutionException) { /* Activity closed. */ }
        return schedule
    }

    private class FastGzip(out: OutputStream) : GZIPOutputStream(out,32768) {
        init { def.setLevel(Deflater.BEST_SPEED) }
    }

    private fun persist(xml: File, file: File, stamp: Long, length: Long, fingerprint: Long,
                        preferred: String, now: Long, schedule: Schedule) {
        try {
            val tmp = File.createTempFile("listings", ".tmp",file.parentFile)
            try {
                DataOutputStream(FastGzip(tmp.outputStream().buffered()).buffered(32768)).use { out ->
                    out.writeInt(VERSION)
                    out.writeLong(stamp)
                    out.writeLong(length)
                    out.writeLong(fingerprint)
                    out.writeUTF(preferred)
                    out.writeLong(now)
                    out.writeInt(schedule.shows.size)
                    for ((id,list) in schedule.shows) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        out.writeUTF(id)
                        out.writeInt(list.size)
                        for (s in list) {
                            out.writeLong(s.start)
                            out.writeLong(s.end)
                            out.writeUTF(s.title)
                            out.writeUTF(s.poster)
                            out.writeUTF(s.description)
                            out.writeUTF(s.language)
                            out.writeUTF(s.descriptionLanguage)
                            out.writeUTF(s.episode)
                            out.writeUTF(s.category)
                        }
                    }
                }
                if (xml.lastModified() == stamp && xml.length() == length) tmp.renameTo(file)
            } finally { tmp.delete() }
        } catch (_: IOException) { /* Low disk space must not hide valid listings. */ }
    }
}

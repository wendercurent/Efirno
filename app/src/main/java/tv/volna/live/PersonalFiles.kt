package tv.volna.live

import android.content.Context
import java.io.*
import java.util.zip.GZIPInputStream

internal const val PERSONAL = "local:"
internal fun personalGuideId(id: String): String? =
    id.takeIf { it.startsWith(PERSONAL) }?.removePrefix(PERSONAL)

internal fun personalM3u(reader: Reader, known: List<Channel>): List<Channel> {
    val channels = linkedMapOf<String,Channel>()
    val blocked = known.filter { it.restricted }.flatMap { listOf(it.id.substringBefore('@'),it.name) +
        it.sources.map { s -> s.url.substringBefore('?') } }.map { it.lowercase() }.toSet()
    val attributes = Regex("""([\w-]+)="([^"]*)""" + "\"")
    var label = ""
    var tags = emptyMap<String,String>()
    var sensitive = false
    reader.buffered().forEachLine { raw ->
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.startsWith("#EXTINF:",true)) {
            label = line.substringAfter(',',"").trim().take(128)
            tags = attributes.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            sensitive = Importer.explicit(line)
        } else if (line.startsWith("#EXTGRP:",true)) {
            sensitive = sensitive || Importer.explicit(line)
        } else if (line.isNotEmpty() && !line.startsWith('#')) {
            if (Importer.usable(line)) {
                val key = tags["tvg-id"]?.trim()?.takeIf { it.isNotBlank() }?.take(200)
                val title = label.ifEmpty { tags["tvg-name"]?.take(128).orEmpty() }.ifEmpty { key ?: "TV ${channels.size+1}" }
                val id = PERSONAL + (key ?: catalogHash((label.ifBlank { line }).toByteArray()))
                val previous = channels[id]
                val locked = previous?.restricted == true || sensitive || Importer.sensitiveStream(title,line) ||
                    key?.substringBefore('@')?.lowercase() in blocked || title.lowercase() in blocked ||
                    line.substringBefore('?').lowercase() in blocked
                val logo = tags["tvg-logo"]?.takeIf { it.startsWith("https://") && Importer.usable(it) }
                val links = (previous?.sources.orEmpty()+Source(line)).distinctBy { it.url }.take(32)
                channels[id] = Channel(id,previous?.name ?: title,tags["group-title"].orEmpty().take(100),"ZZ",
                    if (locked) listOf("xxx") else listOf("other"),emptyList(),emptyList(),locked,links,
                    if (locked) emptyList() else (previous?.logos.orEmpty()+listOfNotNull(logo)).distinct().take(2))
                require(channels.size <= 12000)
            }
            tags = emptyMap()
            sensitive = false
            label = ""
        }
    }
    return channels.values.toList()
}

internal class PersonalFiles(context: Context) {
    private val playlist = File(context.noBackupFilesDir,"personal.bin")
    private val xml = File(context.noBackupFilesDir,"personal.xml")
    fun channels() = if (playlist.exists()) runCatching { CatalogFile.read(playlist.inputStream()) }.getOrDefault(emptyList()) else emptyList()
    fun clear() { playlist.delete(); xml.delete(); GuideCache.sidecar(xml).delete() }

    private fun parse(file: File, rows: List<Channel>, now: Long) = file.inputStream().buffered().use { input ->
        input.mark(2)
        val compressed = input.read()==31 && input.read()==139
        input.reset()
        val src = if (compressed) GZIPInputStream(input) else input
        Guide.parse(src,rows,now)
    }
    fun schedule(rows:List<Channel>):Schedule {
        if (!xml.isFile) return Schedule()
        val local = rows.filter { it.id.startsWith(PERSONAL) && !it.restricted }
        val now = System.currentTimeMillis()
        return runCatching { GuideCache.read(xml,local,now,Lang.locale.language) { parse(xml,local,now) } }.getOrDefault(Schedule())
    }

    fun install(input: InputStream, guide: Boolean, existing: List<Channel>):Int {
        val temp = File.createTempFile("personal",".part",playlist.parentFile)
        try {
            temp.outputStream().use { out ->
                val buffer = ByteArray(32768)
                val limit = if (guide) 32*1024*1024 else 6*1024*1024
                var size = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n<0) break
                    size += n
                    require(size<=limit && !Thread.currentThread().isInterrupted)
                    out.write(buffer,0,n)
                }
            }
            if (guide) {
                val matched = parse(temp,channels().filterNot { it.restricted },System.currentTimeMillis())
                require(matched.shows.isNotEmpty())
                check(temp.renameTo(xml))
                GuideCache.sidecar(xml).delete()
                return matched.shows.size
            }
            val result = temp.reader().use { personalM3u(it,existing) }
            require(result.isNotEmpty())
            CatalogFile.write(result,temp)
            check(temp.renameTo(playlist))
            xml.delete()
            GuideCache.sidecar(xml).delete()
            return result.size
        } finally { temp.delete() }
    }
}

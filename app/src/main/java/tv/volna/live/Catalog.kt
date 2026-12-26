package tv.volna.live

import java.io.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class Source(
    val url: String,
    val height: Int = 0,
    val agent: String = "",
    val referer: String = "",
    val geo: Boolean = false,
    val intermittent: Boolean = false,
    val freeTv: Boolean = false,
) {
    val quality get() = if (height > 0) height.toString() + "p" else tr("Авто", "Auto")
}

data class Channel(
    val id: String,
    val name: String,
    val aliases: String,
    val country: String,
    val categories: List<String>,
    val regions: List<String>,
    val zones: List<String>,
    val restricted: Boolean,
    val sources: List<Source>,
    val logos: List<String> = emptyList()
) {
    // Most channels are never searched. Avoid normalising the whole world at startup.
    @Volatile private var indexedName: String? = null
    val searchKey: String get() = indexedName ?: searchTerms(buildString {
        append(name).append(' ').append(aliases)
        for (region in regions) append(' ').append(region)
        when (id) {
            "AmediaPremium.ru" -> append(" Амедиа Премиум")
            "AmediaHit.ru" -> append(" Амедиа Хит")
            "scifi.ru" -> append(" scifi сай фай фантастика")
            else -> Unit
        }
    }).also { indexedName = it }
    val bestHeight = sources.maxOf { it.height }
    val genres = when {
        restricted -> listOf("xxx")
        id == "scifi.ru" || id == "AmediaPremium.ru" -> listOf("movies", "series")
        else -> categories
    }
}

data class Filters(
    val country: String = "RU",
    val category: String = "",
    val region: String = "",
    val zone: String = "",
    val query: String = "",
    val favoritesOnly: Boolean = false,
    val genres: Set<String> = emptySet(),
    val guideOnly: Boolean = false,
    val onlineOnly: Boolean = false,
    val national: Boolean = false,
    val minHeight: Int = 0
) {
    fun matches(c: Channel, unlocked: Boolean, favorites: Set<String>,
                programme: Show? = null, online: Boolean = false): Boolean =
        (!c.restricted || unlocked) &&
        (!favoritesOnly || c.id in favorites) &&
        (country.isEmpty() || country == c.country) &&
        (category.isEmpty() || category in c.genres) &&
        (genres.isEmpty() || c.genres.any { it in genres }) &&
        (!guideOnly || programme != null) &&
        (!onlineOnly || online) &&
        (minHeight == 0 || c.bestHeight >= minHeight) &&
        (region.isEmpty() || region in c.regions || (national && c.regions.isEmpty() && '@' !in c.id)) &&
        (zone.isEmpty() || zone in c.zones || (national && region.isNotEmpty() && c.regions.isEmpty() && '@' !in c.id)) &&
        (query.isEmpty() || matchesTerms(c.searchKey, query) ||
            (programme != null && matchesTerms(programme.key, query)))
}

// Compact, versioned cache. The same codec and compiler produce the bundled catalogue
// and later updates. No Java object deserialization or reflection on network data.
object CatalogFile {
    private const val VERSION = "Efirno.3"

    private fun DataOutputStream.strings(values: List<String>) {
        writeInt(values.size)
        values.forEach(::writeUTF)
    }

    private fun DataInputStream.count(max: Int) = readInt().also { require(it in 0..max) }
    private fun DataInputStream.strings() = when (val size = count(2048)) {
        0 -> emptyList()
        1 -> listOf(readUTF())
        else -> List(size) { readUTF() }
    }

    fun write(channels: List<Channel>, file: File) {
        file.parentFile?.mkdirs()
        DataOutputStream(GZIPOutputStream(file.outputStream()).buffered()).use { out ->
            out.writeUTF(VERSION)
            out.writeInt(channels.size)
            for (c in channels) with(out) {
                writeUTF(c.id)
                writeUTF(c.name)
                writeUTF(c.aliases)
                writeUTF(c.country)
                strings(c.categories)
                strings(c.regions)
                strings(c.zones)
                writeBoolean(c.restricted)
                writeInt(c.sources.size)
                for (s in c.sources) {
                    writeUTF(s.url)
                    writeInt(s.height)
                    writeUTF(s.agent)
                    writeUTF(s.referer)
                    writeBoolean(s.geo)
                    writeBoolean(s.intermittent)
                    writeBoolean(s.freeTv)
                }
                strings(c.logos)
            }
        }
    }

    fun read(input: InputStream): List<Channel> =
        DataInputStream(GZIPInputStream(input,32768).buffered(65536)).use { stream ->
            with(stream) {
                require(readUTF() == VERSION)
                val result = List(count(100000)) {
                    Channel(readUTF(), readUTF(), readUTF(), readUTF(),
                        strings(), strings(), strings(), readBoolean(),
                        List(count(512)) {
                            Source(readUTF(), readInt(), readUTF(), readUTF(), readBoolean(),
                                readBoolean(), readBoolean())
                        }, strings())
                }
                require(result.isNotEmpty() && read() == -1)
                result
            }
        }
}

package tv.volna.live

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

data class Show(val start: Long, val end: Long, val title: String, val poster: String = "") {
    val key = searchTerms(title)
    fun onAir(now: Long) = now in start until end
    fun hours() = clock.get()!!.let { it.format(Date(start)) + "–" + it.format(Date(end)) }
    companion object {
        private val clock = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() = SimpleDateFormat("HH:mm", Locale.ROOT)
        }
    }
}

private val splitWords = Regex("[^\\p{L}\\p{Nd}]+")
fun searchTerms(text: String) = text.lowercase().replace('ё', 'е').replace(splitWords, " ").trim()
fun matchesTerms(item: String, query: String) = query.isBlank() || query.split(' ').all { it in item }

class Schedule(val shows: Map<String, List<Show>> = emptyMap()) {
    fun current(id: String, now: Long) = shows[id]?.firstOrNull { it.onAir(now) }
    fun next(id: String, now: Long) = shows[id]?.firstOrNull { it.start > now }
    fun match(id: String, query: String, now: Long) =
        shows[id]?.firstOrNull { it.end > now && matchesTerms(it.key, query) }
    fun hasCurrent(now: Long) = shows.values.any { list -> list.any { it.onAir(now) } }
}

// A fixed-size prefix is enough for the XMLTV timestamp, including its UTC offset.
internal fun xmlTime(s: String, cal: Calendar): Long {
    if (s.length < 14) return 0L
    fun pair(i: Int) = (s[i] - '0') * 10 + (s[i + 1] - '0')
    cal.clear()
    cal.set(pair(0) * 100 + pair(2), pair(4) - 1, pair(6), pair(8), pair(10), pair(12))
    val sign = s.indexOfAny(charArrayOf('+','-'), 14)
    val offset = if (sign >= 0 && s.length >= sign + 5)
        (pair(sign + 1) * 60 + pair(sign + 3)) * (if (s[sign] == '-') -1 else 1) else 0
    return cal.timeInMillis - offset * 60000L
}

object Guide {
    private val sources = listOf("https://epg.today/free/rucis.xml.gz", "https://www.open-epg.com/files/russia.xml.gz")
    private val plus = Regex("""\s*\(?\+(\d{1,2})\)?$""")
    private val hd = Regex("""(?i)\s+(?:HD|SD|FHD)$""")
    private fun key(value: String): String {
        val n = value.removeSuffix(".ru").replace(hd, "").replace(plus, " plus$1")
        return searchTerms(n).replace(" ", "")
    }

    private fun mappings(channels: List<Channel>): Map<String, String> {
        val keys = mutableMapOf<String, String>()
        val conflicts = hashSetOf<String>()
        fun add(name: String, id: String) {
            val k = key(name)
            if (k.isBlank()) return
            val old = keys.put(k, id)
            if (old != null && old != id) conflicts.add(k)
        }
        for (c in channels) {
            if (c.country != "RU" || c.restricted) continue
            add(c.name, c.id)
            add(c.id, c.id)
            when (c.id) {
                "ChannelOne.ru" -> add("Первый", c.id)
                "RussiaK.ru" -> { add("Культура", c.id); add("Россия Культура", c.id) }
                "RBKTV.ru" -> add("РБК", c.id)
                "OTR.ru" -> add("ОТР", c.id)
                "AmediaPremium.ru" -> add("Амедиа Премиум", c.id)
                "MatchTV.ru" -> add("Матч ТВ", c.id)
            }
        }
        conflicts.forEach { keys.remove(it) }
        return keys
    }

    fun parse(input: InputStream, channels: List<Channel>, now: Long, days: Int = 1): Schedule {
        val keys = mappings(channels)
        val valid = channels.filter { !it.restricted }.associateBy { it.id }
        val mapped = hashMapOf<String, String>()
        val found = hashMapOf<String, MutableList<Show>>()
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC"))
        val handler = object : DefaultHandler() {
            var id = ""
            var target: String? = null
            var start = 0L
            var stop = 0L
            var title = ""
            var poster = ""
            var capture = ""
            val buf = StringBuilder()
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
            override fun startElement(uri: String?, local: String?, name: String, attrs: Attributes) {
                when (name) {
                    "channel" -> {
                        id = attrs.getValue("id").orEmpty()
                        val exact = id.removeSuffix("@SD").removeSuffix("@HD")
                        if (exact in valid) mapped[id] = exact
                    }
                    "programme" -> {
                        title = ""
                        poster = ""
                        target = mapped[attrs.getValue("channel")] ?: return
                        start = xmlTime(attrs.getValue("start").orEmpty(), cal)
                        stop = xmlTime(attrs.getValue("stop").orEmpty(), cal)
                        if (start <= 0 || stop <= now || start > now + days * 86400000L || stop <= start ||
                            stop - start > 86400000L) target = null
                    }
                    "icon" -> if (target != null && poster.isEmpty()) {
                        poster = attrs.getValue("src")?.takeIf { it.startsWith("https://") && it.length <= 2048 }.orEmpty()
                    }
                    "title", "display-name" -> if ((name == "display-name" && id.isNotBlank()) || target != null) {
                        capture = name
                        buf.setLength(0)
                    }
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (capture.isNotEmpty() && buf.length < 320) buf.append(ch, start, minOf(length, 320 - buf.length))
            }
            override fun endElement(uri: String?, local: String?, name: String) {
                if (name == capture) {
                    val value = buf.toString().trim()
                    if (name == "display-name" && id !in mapped) keys[key(value)]?.let { mapped[id] = it }
                    if (name == "title" && title.isEmpty()) title = value
                    capture = ""
                }
                if (name == "channel") id = ""
                if (name == "programme") {
                    if (title.isNotBlank()) target?.let {
                        val list = found.getOrPut(it) { mutableListOf() }
                        if (list.size < 1440 * days) list.add(Show(start, stop, title, poster))
                    }
                    target = null
                }
            }
        }
        val limited = object : FilterInputStream(input) {
            var remaining = 256 * 1024 * 1024
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                check(!Thread.currentThread().isInterrupted && remaining > 0)
                val n = super.read(b, off, minOf(len, remaining))
                if (n > 0) remaining -= n
                return n
            }
        }
        SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }.newSAXParser().parse(limited, handler)
        return Schedule(found.mapValues { (_, rows) -> rows.sortedBy { it.start }.distinctBy { it.start } })
    }

    // Optional short-lived local cache for a side-loaded APK. Never extend the provider's timestamps.
    internal fun initial(input: InputStream, channels: List<Channel>, now: Long): Schedule {
        val allowed = channels.asSequence().filterNot { it.restricted }.map { it.id }.toHashSet()
        val shows = mutableMapOf<String, MutableList<Show>>()
        DataInputStream(GZIPInputStream(input.buffered()).buffered()).use { data ->
            if (data.readLong() <= now) return Schedule()
            repeat(data.readInt()) {
                val id = data.readUTF()
                repeat(data.readInt()) {
                    val start = data.readLong()
                    val end = data.readLong()
                    val title = data.readUTF()
                    if (id in allowed && end > now && start <= now + 86400000L)
                        shows.getOrPut(id) { mutableListOf() }.add(Show(start, end, title))
                }
            }
        }
        return Schedule(shows)
    }

    fun load(directory: File, channels: List<Channel>, force: Boolean, network: Boolean = true, seed: () -> InputStream): Schedule {
        val cache = File(directory, "guide.xml.gz")
        val now = System.currentTimeMillis()
        fun read(file: File) = GZIPInputStream(file.inputStream().buffered()).use { parse(it, channels, now) }
        val cached = if (cache.isFile) runCatching { read(cache) }.getOrNull() else null
        val old = if (cached?.hasCurrent(now) == true) cached else
            runCatching { seed().use { initial(it, channels, now) } }.getOrNull() ?: cached
        // The weekly provider allows one download per IP. Use the complete cached guide until it expires.
        if (!force && old?.hasCurrent(now) == true) return old
        if (!network) return old ?: Schedule()
        val tmp = File.createTempFile("guide", ".part", directory)
        try {
            for (url in sources) {
                if (Thread.currentThread().isInterrupted) break
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 8000
                    conn.readTimeout = 20000
                    conn.setRequestProperty("User-Agent", APP_USER_AGENT)
                    conn.setRequestProperty("Accept-Encoding", "identity")
                    if (conn.responseCode != 200 || conn.url.protocol != "https") continue
                    conn.inputStream.buffered().use { input ->
                        tmp.outputStream().buffered().use { out ->
                            var size = 0
                            val b = ByteArray(32768)
                            while (true) {
                                val n = input.read(b)
                                if (n < 0) break
                                size += n
                                check(size <= 32 * 1024 * 1024 && !Thread.currentThread().isInterrupted)
                                out.write(b, 0, n)
                            }
                        }
                    }
                    val result = read(tmp)
                    if (result.hasCurrent(now)) {
                        tmp.renameTo(cache)
                        return result
                    }
                } catch (error: Exception) {
                    android.util.Log.w("Efirno", "Guide unavailable via " + conn.url.host + " (" + error.javaClass.simpleName + ")")
                } finally { conn.disconnect() }
            }
        } finally { tmp.delete() }
        return old ?: Schedule()
    }
}

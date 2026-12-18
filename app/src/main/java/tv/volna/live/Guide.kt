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

data class Show(val start: Long, val end: Long, val title: String, val poster: String = "", val description: String = "") {
    private val originalKey = searchTerms(title)
    @Volatile private var searchIndex = originalKey
    @Volatile var translation = ""
        set(value) {
            if (field == value) return
            field = value
            searchIndex = if (value.isBlank()) originalKey else originalKey + " " + searchTerms(value)
        }
    @Volatile var translatedDescription = ""
    val displayTitle get() = translation.takeIf { it.isNotBlank() && it != title }?.let { "$it · Google Translate" } ?: title
    val key get() = searchIndex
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
    private val providers = mapOf(
        "AL" to "albania", "AR" to "argentina", "AU" to "australia", "AT" to "austria",
        "BB" to "barbados", "BE" to "belgium", "BO" to "bolivia", "BA" to "bosnia",
        "BR" to "brazil", "BG" to "bulgaria", "CA" to "canada", "CL" to "chile",
        "CN" to "china", "CO" to "colombia", "CR" to "costarica", "HR" to "croatia",
        "CY" to "cyprus", "CZ" to "czech", "DK" to "denmark", "DO" to "dominican",
        "EC" to "ecuador", "EG" to "egypt", "SV" to "elsalvador", "EE" to "estonia",
        "FI" to "finland", "FR" to "france", "GE" to "georgia", "DE" to "germany",
        "GH" to "ghana", "GR" to "greece", "GT" to "guatemala", "HN" to "honduras",
        "HK" to "hongkong", "HU" to "hungary", "IS" to "iceland", "IN" to "india",
        "ID" to "indonesia", "IE" to "ireland", "IL" to "israel", "IT" to "italy",
        "CI" to "ivorycoast", "JM" to "jamaica", "JP" to "japan", "KE" to "kenya",
        "KR" to "korea", "LV" to "latvia", "LT" to "lithuania", "LU" to "luxembourg",
        "MO" to "macau", "MK" to "macedonia", "MG" to "madagascar", "MW" to "malawi",
        "MY" to "malaysia", "MT" to "malta", "MU" to "mauritius", "MX" to "mexico",
        "MD" to "moldova", "MN" to "mongolia", "ME" to "montenegro", "MA" to "morocco",
        "MZ" to "mozambique", "NA" to "namibia", "NL" to "netherlands", "NC" to "newcaledonia",
        "NZ" to "newzealand", "NG" to "nigeria", "NO" to "norway", "PK" to "pakistan",
        "PS" to "palestine", "PA" to "panama", "PY" to "paraguay", "PE" to "peru",
        "PH" to "philippines", "PL" to "poland", "PT" to "portugal", "PR" to "puertorico",
        "QA" to "qatar", "RE" to "reunion", "RO" to "romania", "RU" to "russia",
        "SA" to "saudiarabia", "SN" to "senegal", "RS" to "serbia", "SG" to "singapore",
        "SK" to "slovakia", "SI" to "slovenia", "ZA" to "southafrica", "ES" to "spain",
        "SE" to "sweden", "CH" to "switzerland", "TW" to "taiwan", "TZ" to "tanzania",
        "TH" to "thailand", "TT" to "trinidad", "TR" to "turkey", "AE" to "uae",
        "UG" to "uganda", "UA" to "ukraine", "UK" to "unitedkingdom", "US" to "unitedstates",
        "UY" to "uruguay", "UZ" to "uzbekistan", "VE" to "venezuela", "VN" to "vietnam",
        "ZM" to "zambia", "ZW" to "zimbabwe"
    )
    internal fun sources(country: String): List<String> {
        if (country == "KR") return KoreanGuide.sources
        val slug = providers[country] ?: return emptyList()
        val open = "https://www.open-epg.com/files/$slug.xml.gz"
        return if (country == "RU") listOf("https://epg.today/free/rucis.xml.gz", open,
            "https://epg.iptvx.one/epg_lite.xml.gz") else listOf(open)
    }

    /** Keep the primary provider's times; only fill genuinely vacant slots. */
    internal fun supplement(primary: Schedule, extra: Schedule): Schedule {
        val merged = primary.shows.toMutableMap()
        for ((id,list) in extra.shows) {
            val main = merged[id].orEmpty()
            if (main.isEmpty()) { merged[id] = list; continue }
            var i = 0
            val gaps = list.filter { item ->
                while (i < main.size && main[i].end <= item.start) i++
                i == main.size || main[i].start >= item.end
            }
            if (gaps.isNotEmpty()) merged[id] = (main + gaps).sortedBy { it.start }
        }
        return Schedule(merged)
    }

    private val suffix = Regex("""(?i)\.[a-z]{2}$""")
    private val plus = Regex("""\s*\(?\+(\d{1,2})\)?$""")
    private val hd = Regex("""(?i)\s+(?:HD|SD|FHD)$""")
    private fun key(value: String): String {
        val n = value.replace(suffix, "").replace(hd, "").replace(plus, " plus$1")
        return searchTerms(if (n.endsWith("+")) n.dropLast(1) + " plus" else n).replace(" ", "")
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
            if (c.restricted) continue
            add(c.name, c.id)
            add(c.id, c.id)
            if (c.country == "KR") KoreanGuide.names[c.id]?.let { add(it,c.id) }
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
            var description = ""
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
                        else keys[key(exact)]?.let { mapped[id] = it }
                    }
                    "programme" -> {
                        title = ""
                        description = ""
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
                    "title", "desc", "display-name" -> if ((name == "display-name" && id.isNotBlank()) || target != null) {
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
                    if (name == "desc" && description.isBlank() && (valid[target]?.country != "KR" || KoreanGuide.readable(value))) description = value
                    if (name == "display-name" && id !in mapped) keys[key(value)]?.let { mapped[id] = it }
                    if (name == "title" && title.isEmpty() &&
                        (valid[target]?.country != "KR" || KoreanGuide.readable(value))) title = value
                    capture = ""
                }
                if (name == "channel") id = ""
                if (name == "programme") {
                    if (title.isNotBlank()) target?.let {
                        val list = found.getOrPut(it) { mutableListOf() }
                        if (list.size < 1440 * days) list.add(Show(start, stop, title, poster, description))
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
        }.newSAXParser().parse(
            if (channels.isNotEmpty() && channels.all { it.country == "KR" })
                InputSource(KoreanGuide.XmlReader(limited.reader(Charsets.UTF_8)))
            else InputSource(limited), handler)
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

    internal fun load(directory: File, channels: List<Channel>, force: Boolean, network: Boolean = true,
             country: String = "RU", report: ((TransferStatus) -> Unit)? = null, seed: () -> InputStream): Schedule {
        val urls = sources(country)
        if (urls.isEmpty()) return Schedule()
        val local = channels.filter { it.country == country && !it.restricted }
        if (local.isEmpty()) return Schedule()
        val now = System.currentTimeMillis()
        // Do not mistake the old, damaged Open-EPG feed for a current Korean listing.
        fun cache(i: Int) = File(directory, when {
            country == "KR" -> "guide-KR-v2-$i.xml.gz"
            country == "RU" && i == 0 -> "guide.xml.gz"
            else -> "guide-$country-$i.xml.gz"
        })
        fun read(file: File) = GZIPInputStream(file.inputStream().buffered()).use { parse(it, local, now) }
        var old = Schedule()
        val cached = mutableSetOf<Int>()
        for (i in urls.indices) {
            val saved = cache(i)
            if (saved.isFile) runCatching { read(saved) }.getOrNull()?.let {
                old = supplement(old,it)
                if (it.hasCurrent(now)) cached.add(i)
            }
        }
        if (country == "RU" && !old.hasCurrent(now)) {
            runCatching { seed().use { initial(it, local, now) } }.getOrNull()?.let { old = supplement(old,it) }
        }
        val korea = country == "KR"
        if (!network || !force && old.hasCurrent(now) && (!korea || cached.size == urls.size)) return old
        val tmp = File.createTempFile("guide", ".part", directory)
        try {
            var fresh = Schedule()
            for ((i,url) in urls.withIndex()) {
                if (korea) {
                    // The two providers cover different channels. Reuse valid, recently
                    // downloaded files, including during repeated manual refreshes.
                    if (i in cached && (!force || now - cache(i).lastModified() in 0 until 43200000L)) continue
                } else {
                    if (fresh.hasCurrent(now) && (!force || i >= 2)) break
                    if (i >= 2 && old.hasCurrent(now)) break
                }
                if (Thread.currentThread().isInterrupted) break
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    val source = tr("Источник ","Source ") + (i + 1)
                    report?.invoke(TransferStatus(source + tr(" · Подключаемся…"," · Connecting…")))
                    conn.connectTimeout = 8000
                    conn.readTimeout = 20000
                    conn.setRequestProperty("User-Agent", APP_USER_AGENT)
                    conn.setRequestProperty("Accept-Encoding", "identity")
                    if (conn.responseCode != 200 || conn.url.protocol != "https") continue
                    conn.inputStream.buffered().use { input ->
                        tmp.outputStream().buffered().use { out ->
                            val meter = ByteMeter(source,conn.contentLength.toLong(),report)
                            var size = 0
                            val b = ByteArray(32768)
                            while (true) {
                                val n = input.read(b)
                                if (n < 0) break
                                size += n
                                check(size <= 32 * 1024 * 1024 && !Thread.currentThread().isInterrupted)
                                out.write(b, 0, n)
                                meter.update(size)
                            }
                        }
                    }
                    report?.invoke(TransferStatus(tr("Обработка программы…","Processing listings…")))
                    val result = read(tmp)
                    if (result.hasCurrent(now)) {
                        tmp.renameTo(cache(i))
                        fresh = supplement(fresh,result)
                        // Bound disk use when browsing multiple countries.
                        directory.listFiles()?.filter { it.name.startsWith("guide-") && it.name.endsWith(".xml.gz") }
                            ?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
                    }
                } catch (error: Exception) {
                    android.util.Log.w("Efirno", "Guide unavailable via " + conn.url.host + " (" + error.javaClass.simpleName + ")")
                } finally { conn.disconnect() }
            }
            return supplement(fresh,old)
        } finally { tmp.delete() }
    }
}

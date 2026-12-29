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

data class Show(val start: Long, val end: Long, val title: String, val poster: String = "", val description: String = "",
    val language: String = "", val descriptionLanguage: String = "", val episode: String = "", val category: String = "") {
    val original get() = if (episode.isBlank() || episode == title) title else "$title · $episode"
    @Volatile private var indexedTitle: String? = null
    @Volatile var translation = ""
    @Volatile var translatedDescription = ""
    val displayTitle get() = translation.takeIf { it.isNotBlank() && it != original }?.let { "$it · Google Translate" } ?: original
    val key: String get() {
        val base = indexedTitle ?: searchTerms(original).also { indexedTitle = it }
        val translated = translation
        return if (translated.isBlank()) base else base + " " + searchTerms(translated)
    }
    fun onAir(now: Long) = now in start until end
    fun hours() = clock.get()!!.let { it.format(Date(start)) + "–" + it.format(Date(end)) }
    companion object {
        private val clock = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() = SimpleDateFormat("HH:mm", Locale.ROOT)
        }
    }
}

private val splitWords = Regex("[^\\p{L}\\p{Nd}]+")
fun searchTerms(text: String): String {
    val lower = text.lowercase().replace('ё', 'е')
    // Keep the Unicode regex for supplementary code points.
    if (lower.any { it.isSurrogate() }) return lower.replace(splitWords, " ").trim()
    return buildString(lower.length) {
        var space = false
        for (ch in lower) {
            if (ch.isLetterOrDigit()) {
                if (space) append(' ')
                append(ch)
                space = false
            } else space = isNotEmpty()
        }
    }
}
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
    // Country-specific XMLTV files only. The global and US Open-EPG
    // dumps exceed the download or decompression limit on small devices.
    private val regional = """AE1 AL1 AR1 AT1 AU1 BA1 BB1 BE2 BG1 BR1 CA2 CH1 CL1 CO1 CR1 CY1 CZ1
        DE1 DK1 DO1 EC1 ES1 FI1 FR1 GR1 HK1 HR1 HU1 ID1 IE1 IL1 IN1 IT1 JM1 JP2 KE1 KZ1 LT1 LU1 LV1
        MN1 MT1 MX1 MY1 NG1 NL1 NO1 NZ1 PA1 PE1 PH2 PL1 PT1 RO1 RS1 SA2 SE1 SG1 SK1 SV1 TH1 TR1
        UA1 UK1 US2 UY1 VN1 ZA1""".split(Regex("\\s+")).associateBy { it.take(2) }

    internal fun sources(country: String): List<String> {
        val open = providers[country]?.let { "https://www.open-epg.com/files/$it.xml.gz" }
        val share = regional[country]?.let { "https://epgshare01.online/epgshare01/epg_ripper_$it.xml.gz" }
        return when (country) {
            "KR" -> KoreanGuide.sources
            "RU" -> listOfNotNull(open,RegionalGuide.EPGX,"https://epg.today/free/rucis.xml.gz")
            "US" -> listOfNotNull(share)
            "BY","KG","AM","AZ","TJ","TM" -> listOf("https://epg.today/free/rucis.xml.gz",RegionalGuide.EPGX)
            "KZ","MD","UZ" -> listOfNotNull("https://epg.today/free/rucis.xml.gz",open,share)
            "NZ" -> listOfNotNull("https://i.mjh.nz/nz/epg.xml.gz",open,share)
            "ES" -> listOfNotNull(open,"https://www.tdtchannels.com/epg/TV.xml.gz",share)
            else -> listOfNotNull(open,share)
        } + WorldGuide.sources(country) + PlatformGuide.sources(country) + StationGuide.sources(country)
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
            val sameTime = list.associateBy { it.start }
            val enriched = main.map { show ->
                val detail = sameTime[show.start]
                if (detail == null || detail.end != show.end ||
                    searchTerms(detail.title) != searchTerms(show.title) ||
                    (show.episode.isNotEmpty() && detail.episode.isNotEmpty() && show.episode != detail.episode)) show
                else show.copy(description = show.description.ifBlank { detail.description },
                    descriptionLanguage = if (show.description.isBlank()) detail.descriptionLanguage else show.descriptionLanguage,
                    episode = show.episode.ifBlank { detail.episode }, poster = show.poster.ifBlank { detail.poster },
                    category = show.category.ifBlank { detail.category })
            }
            merged[id] = if (gaps.isEmpty()) enriched else (enriched + gaps).sortedBy { it.start }
        }
        return Schedule(merged)
    }

    private val suffix = Regex("""(?i)\.[a-z]{2}\d?$""")
    private val plus = Regex("""\s*\(?\+(\d{1,2})\)?$""")
    private val hd = Regex("""(?i)[.\s]+(?:HD|SD|FHD)$""")
    private val minus = Regex("""\(-([0-9]+)\)$""")
    private val placeholders = setOf(
        "tba", "tbd", "unknown show", "to be announced", "movie to be announced",
        "no programme information", "no program information", "tv guide is not available",
        "the schedule is not available", "программа отсутствует", "нет данных о передаче"
    )

    // An aggregator may mix different stations under one XMLTV ID. Leave a gap that
    // another provider can fill, without moving start times or inventing an end time.
    private fun unambiguous(rows: List<Show>): List<Show> {
        if (rows.indices.none { it > 0 && rows[it - 1].end > rows[it].start }) return rows
        val unique = ArrayList<Show>(rows.size)
        for (row in rows) {
            val last = unique.lastOrNull()
            if (last != null && row.start < last.end && row.start - last.start <= 60000L &&
                kotlin.math.abs(last.end - row.end) <= 60000L && last.title == row.title &&
                last.episode == row.episode) continue
            unique.add(row)
        }
        var end = 0L
        return unique.filterIndexed { i, row ->
            val free = row.start >= end && (i == unique.lastIndex || row.end <= unique[i + 1].start)
            end = maxOf(end, row.end)
            free
        }
    }

    private fun key(value: String): String {
        val n = value.replace(suffix, "").trimEnd('.').replace(hd, "").replace(plus, " plus$1")
            .replace(minus," minus$1")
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
            if (c.restricted || Importer.isEdition(c.id)) continue
            // A FAST title can belong to a different stream in a national listings file.
            if (PlatformGuide.hasPlatformId(c)) continue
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
                "BBCOne.uk@LondonHD" -> add("BBC.One.Lon.HD.uk",c.id)
                "BBCOne.uk@NorthernIrelandHD" -> add("BBC.One.NI.HD.uk",c.id)
                "BBCOne.uk@EastMidlandsHD" -> add("BBC.One.E.Mid.HD.uk",c.id)
                "BBCOne.uk@NorthWestHD" -> add("BBC.One.N.West.HD.uk",c.id)
                "FujiTV.jp@JOCXDTV" -> add("フジテレビ.jp",c.id)
                "NipponTV.jp@JOAXDTV" -> add("日本テレビ.jp",c.id)
                "TVAsahi.jp@JOEXDTV" -> add("テレビ朝日.jp",c.id)
                "ShopChannel.jp" -> add("ショップチャンネル.jp",c.id)
                "Channel9.au@Sydney" -> add("9Sydney.au",c.id)
                "WhakaataMaori.nz" -> add("mjh-maori-tv",c.id)
                "ParliamentTV.nz" -> add("mjh-parliament-tv",c.id)
            }
        }
        conflicts.forEach { keys.remove(it) }
        return keys
    }

    fun parse(input: InputStream, channels: List<Channel>, now: Long, days: Int = 1, preferred: String = Lang.locale.language,
              sourceUrl: String = ""): Schedule {
        val strict = WorldGuide.strict(sourceUrl)
        val keys = if (strict) emptyMap() else mappings(channels)
        val valid = channels.filter { !it.restricted }.associateBy { it.id }
        val regional = RegionalGuide.stations(sourceUrl)
        val stations = StationGuide.feed(sourceUrl)
        val candidates = PlatformGuide.feed(sourceUrl)?.index(valid.values)
            ?: stations?.takeIf { StationGuide.requiresTitle(sourceUrl) }?.let { feed ->
                feed.ids.mapValues { valid[it.value]?.takeIf(feed::accepts) }
            }
        val assigned = hashSetOf<String>()
        val mapped = hashMapOf<String, String>()
        if (!strict) for (c in valid.values) {
            personalGuideId(c.id)?.let { mapped[it] = c.id }
            if (!c.id.startsWith(PERSONAL)) c.aliases.split(" [xmltv=").drop(1).forEach {
                mapped[it.substringBefore(']')] = c.id
            }
        }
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
            var titleLang = ""
            var descLang = ""
            var lang = ""
            var episode = ""
            var category = ""
            var capture = ""
            val buf = StringBuilder()
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
            override fun startElement(uri: String?, local: String?, name: String, attrs: Attributes) {
                when (name) {
                    "channel" -> {
                        id = attrs.getValue("id").orEmpty()
                        if (id.isBlank() || id in mapped || candidates != null) return
                        val pinned = regional?.get(id) ?: stations?.ids?.get(id)
                        if (pinned != null || stations != null) {
                            val ch = valid[pinned]
                            if (ch != null && (stations == null || stations.accepts(ch))) mapped[id] = ch.id
                            id = "" // A missing local edition must not fall through to a national name.
                            return
                        }
                        val exact = WorldGuide.channelId(sourceUrl,id) ?: return
                        if (exact in valid) mapped[id] = exact
                        else if (!strict) keys[key(exact)]?.let { mapped[id] = it }
                    }
                    "programme" -> {
                        title = ""
                        titleLang = ""
                        descLang = ""
                        episode = ""
                        category = ""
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
                    "title", "desc", "display-name", "sub-title", "category" -> if (target != null ||
                        (name == "display-name" && id.isNotBlank() && (!strict || candidates?.containsKey(id) == true))) {
                        capture = name
                        lang = captionLanguage(attrs.getValue("lang"))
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
                    if (name == "display-name" && id !in mapped) {
                        if (candidates == null) keys[key(value)]?.let { mapped[id] = it }
                        else candidates[id]?.let { ch ->
                            if (PlatformGuide.matches(ch, value) && assigned.add(ch.id)) mapped[id] = ch.id
                        }
                    }
                    if (value.isNotEmpty() && (valid[target]?.country != "KR" || KoreanGuide.readable(value))) {
                        when (name) {
                            "title" -> if (title.isEmpty() || lang == preferred && titleLang != preferred) {
                                title = value
                                titleLang = lang
                            }
                            "desc" -> if (description.isEmpty() || lang == preferred && descLang != preferred) {
                                description = value
                                descLang = lang
                            }
                            "sub-title" -> if (episode.isEmpty() || lang == preferred) episode = value
                            "category" -> if (category.isEmpty()) category = value
                        }
                    }
                    capture = ""
                }
                if (name == "channel") id = ""
                if (name == "programme") {
                    if (title.isNotBlank() && (sourceUrl.isEmpty() || title.trimEnd('.').lowercase() !in placeholders)) target?.let {
                        val list = found.getOrPut(it) { mutableListOf() }
                        if (list.size < 1440 * days) list.add(Show(start,stop,title,poster,description,titleLang,descLang,episode,category))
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
            if (!strict && channels.isNotEmpty() && channels.all { it.country == "KR" })
                InputSource(KoreanGuide.XmlReader(limited.reader(Charsets.UTF_8)))
            else InputSource(limited), handler)
        return Schedule(found.mapValues { (_, rows) ->
            val sorted = rows.sortedBy { it.start }
            if (sourceUrl.isEmpty()) sorted.distinctBy { it.start } else unambiguous(sorted)
        }.filterValues { it.isNotEmpty() })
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
             country: String = "RU", report: ((TransferStatus) -> Unit)? = null,
             preferred: String = Lang.locale.language, partial: ((Schedule) -> Unit)? = null,
             indexWriter: java.util.concurrent.Executor? = null, seed: () -> InputStream): Schedule {
        val local = channels.filter { it.country == country && !it.restricted }
        if (local.isEmpty()) return Schedule()
        val urls = sources(country).filter { url ->
            PlatformGuide.feed(url)?.let { feed -> local.any(feed::appliesTo) }
                ?: StationGuide.feed(url)?.let { feed -> local.any { it.id in feed.ids.values } }
                ?: true
        }
        if (urls.isEmpty()) return Schedule()
        val now = System.currentTimeMillis()
        // A provider can move in the list between releases. Never treat another
        // provider's valid cache as proof this feed has been downloaded.
        fun cache(i: Int): File {
            val area = if (WorldGuide.shared(urls[i]) || PlatformGuide.feed(urls[i]) != null) "world" else country
            return File(directory,"guide-$area-" + urls[i].hashCode() + ".xml.gz")
        }
        val selected = urls.indices.mapTo(hashSetOf()) { cache(it) }
        fun read(file: File, i: Int) = file.inputStream().buffered().use { input ->
            input.mark(2)
            val compressed = input.read() == 0x1f && input.read() == 0x8b
            input.reset()
            val xml = if (compressed) GZIPInputStream(input) else input
            xml.use { parse(it,local,now,preferred=preferred,sourceUrl=urls[i]) }
        }
        var old = Schedule()
        val bySource = sortedMapOf<Int,Schedule>()
        val cached = mutableSetOf<Int>()
        var previewed = false
        for (i in urls.indices) {
            val saved = cache(i)
            if (saved.isFile) runCatching { GuideCache.read(saved,local,now,preferred,indexWriter) { read(saved,i) } }.getOrNull()?.let {
                bySource[i] = it
                old = supplement(old,it)
                // A valid global file may have no programme right now for this particular country.
                if (it.hasCurrent(now) || WorldGuide.shared(urls[i]) ||
                    (WorldGuide.strict(urls[i]) && it.shows.isNotEmpty())) cached.add(i)
                if (it.hasCurrent(now)) {
                    if (!previewed && i < urls.lastIndex && cache(i+1).isFile) {
                        previewed = true
                        partial?.invoke(old)
                    }
                }
            }
        }
        if (country == "RU" && !old.hasCurrent(now)) {
            runCatching { seed().use { initial(it, local, now) } }.getOrNull()?.let { old = supplement(old,it) }
        }
        if (!network) return old
        fun freshCache(i: Int): Boolean {
            val ttl = if (urls[i].startsWith("https://epg.today/free/")) 7 * 86400000L else 21600000L
            return i in cached && now - cache(i).lastModified() in 0 until ttl
        }
        if (!force && urls.indices.all(::freshCache)) return old
        if (!previewed && old.hasCurrent(now)) partial?.invoke(old)
        val tmp = File.createTempFile("guide", ".part", directory)
        try {
            var updated = false
            var shown = old.hasCurrent(now)
            for ((i,url) in urls.withIndex()) {
                if (!force && freshCache(i)) continue
                if (Thread.currentThread().isInterrupted) break
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    val source = "${i + 1}/${urls.size} · " + conn.url.host.removePrefix("www.")
                    report?.invoke(TransferStatus(source + tr(" · Подключаемся…"," · Connecting…")))
                    conn.connectTimeout = 8000
                    conn.readTimeout = 20000
                    conn.setRequestProperty("User-Agent", APP_USER_AGENT)
                    conn.setRequestProperty("Accept-Encoding", StationGuide.encoding(url))
                    if (conn.responseCode != 200 || conn.url.protocol != "https") continue
                    if (conn.contentLength > 32 * 1024 * 1024) continue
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
                    val result = read(tmp,i)
                    if (result.hasCurrent(now) || (WorldGuide.strict(url) && result.shows.isNotEmpty() && i !in cached)) {
                        if (tmp.renameTo(cache(i))) {
                            GuideCache.sidecar(cache(i)).delete()
                            GuideCache.read(cache(i),local,now,preferred,indexWriter) { result }
                        }
                        bySource[i] = result
                        updated = true
                        if (!shown && i < urls.lastIndex && result.hasCurrent(now)) {
                            shown = true
                            partial?.invoke(bySource.values.fold(Schedule(),::supplement))
                        }
                        // Keep this country's files together, including still-fresh shared feeds.
                        directory.listFiles()?.filter { it !in selected && it.name.startsWith("guide-") && it.name.endsWith(".xml.gz") }
                            ?.sortedByDescending { it.lastModified() }?.drop(maxOf(0, 8 - selected.size))
                            ?.forEach { if (it.delete()) GuideCache.sidecar(it).delete() }
                    }
                } catch (error: Exception) {
                    android.util.Log.w("Efirno", "Guide unavailable via " + conn.url.host + " (" + error.javaClass.simpleName + ")")
                } finally { conn.disconnect() }
            }
            return if (!updated) old else bySource.values.fold(Schedule(),::supplement)
        } finally { tmp.delete() }
    }
}

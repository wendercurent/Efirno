package tv.volna.live

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.File
import java.net.URI

internal fun JsonObject.str(field: String) = get(field)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
private fun JsonObject.list(field: String) = getAsJsonArray(field)?.map { it.asString }.orEmpty()

internal fun File.rows(handle: (JsonObject) -> Unit) {
    JsonReader(bufferedReader()).use { reader ->
        reader.beginArray()
        while (reader.hasNext()) handle(JsonParser.parseReader(reader).asJsonObject)
        reader.endArray()
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
}

object Importer {
    // Assess the channel and feed, never a song or an individual XMLTV programme.
    // Random URL signatures can contain "XXX". Adult Swim is a network name.
    private val adult = Regex(
        """(?i)(?<![\p{L}\d])xxx(?![\p{L}\d])|(?<!\d)18\s*\+|nsfw|эрот|порно|porn|eroti|onlyfans|playboy|\bsex\b|sexy|18\s*плюс"""
    )
    private val musicOrAnimation = Regex("""(?i)adult[\s._-]*(swim|animation|contemporary)|pop[\s._-]*adult""")
    internal fun explicit(label: String) = adult.containsMatchIn(label) ||
        musicOrAnimation.replace(label,"").contains("adult",true)
    internal fun sensitiveStream(title: String, url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#')
        return explicit(title) || explicit(path)
    }
    private val cyrillic = Regex("[А-Яа-яЁё]")
    private val number = Regex("""\d+""")
    private val localIp = Regex("""(127|10|0|169\.254|192\.168|172\.(1[6-9]|2\d|3[01]))\..*""")
    private val tvg = Regex("tvg-id=\"([^\"]+)\"")
    private val standard = setOf("", "SD", "HD", "FHD", "UHD", "4K")
    private val priority = listOf("RussiaK.ru", "Russia24.ru", "ChannelOne.ru", "Russia1.ru",
        "Carousel.ru", "Mir.ru", "RBKTV.ru", "Samara24.ru", "SamaraGIS.ru", "OTR.ru")

    // VGTRK frequently uses the national SD/HD feed ID for local editions.
    // Group local resolutions by studio, never into the national failover list.
    private val studios = """
        abakan KK anadyr CHU arhangelsk ARK astrahan AST barnaul ALT belgorod BEL
        birobidgan YEV blagoveshensk AMU bryansk BRY cheboksar CU chelyabinsk CHE
        cherkessk KC chita ZAB ekaterinburg SVE elista KL gornoaltaysk AL grozniy CE
        habarovsk KHA hantimansisk KHM igevsk UD irkutsk IRK ivanovo IVA kaliningrad KGD
        kaluga KLU kazan TA kemerovo KEM kirov KIR kisil TY kostroma KOS krasnodar KDA
        krasnoyarsk KYA kurgan KGN kursk KRS lipetsk LIP magadan MAG mahachkala DA
        maykop AD murmansk MUR nalchik KB nazran IN nigniynovgorod NIZ novosibirsk NVS
        omsk OMS orel ORL orenburg ORE penza PNZ perm PER petropavlosk KAM petrozavodsk KR
        pskov PSK rostovdon ROS ryazan RYA salehad YAN samara SAM saransk MO saratov SAR
        siktivkar KO smolensk SMO sochi KDA spb SPE stavropol STA tambov TAM tomsk TOM
        tula TUL tumen TYU tver TVE ufa BA ugnosahalinsk SAK ulanude BU ulyanovsk ULY
        velikiy-novgorod NGR vladikavkaz SE vladimir VLA vladivostok PRI volgograd VGG
        vologda VLG voroneg VOR yakutsk SA yaroslavl YAR yoshkar-ola ME
    """.trim().split(Regex("""\s+""")).chunked(2).associate { it.first() to "RU-" + it.last() }

    private data class Meta(val name: String, val aliases: String, val country: String,
                            val categories: List<String>, val restricted: Boolean)
    private data class Feed(val name: String, val areas: List<String>, val zones: List<String>)
    private data class Key(val id: String, val version: String)

    internal fun usable(url: String): Boolean {
        if (url.length !in 10..4096 || url.any { it <= ' ' }) return false
        val uri = try { URI(url) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        return uri.scheme in setOf("https", "http") && uri.userInfo == null &&
            '.' in host && !host.endsWith(".local") && !host.endsWith(".localhost") &&
            !localIp.matches(host) && !host.contains(':')
    }

    private fun header(value: String) = value.takeIf {
        it.length <= 512 && it.all { c -> c in ' '..'~' }
    }.orEmpty()

    private val tvgLogo = Regex("tvg-logo=\"([^\"]+)\"")
    // This directory omits tvg-id. Only use reviewed, unambiguous channel/edition pairs.
    private val publicIds = mapOf(
        "DW English" to "DW.de@English", "DW Arabic" to "DW.de@Arabic", "DW Español" to "DW.de@Espanol",
        "France 24 English" to "France24.fr@English", "France 24 Arabic" to "France24.fr@Arabic",
        "France 24 Español" to "France24.fr@Spanish", "BBC Arabic" to "BBCArabic.uk",
        "BBC Persian" to "BBCPersian.uk", "ABC News Live" to "ABCNewsLive.us", "Alhurra" to "Alhurra.us",
        "Al Jazeera English" to "AlJazeera.qa@English", "Al Jazeera Arabic" to "AlJazeera.qa@Arabic",
        "CGTN" to "CGTN.cn", "CGTN Russian" to "CGTNRussian.cn", "CGTN Spanish" to "CGTNSpanish.cn",
        "CGTN Arabic" to "CGTNArabic.cn", "CGTN French" to "CGTNFrench.cn",
        "Euronews English" to "EuronewsEnglish.fr", "TRT World" to "TRTWorld.tr",
        "NHK World-Japan" to "NHKWorldJapan.jp", "DD News" to "DDNews.in", "Belarus 24" to "Belarus24.by",
        "Red Bull TV" to "RedBullTV.at", "Esport3" to "Esport3.es", "TVRI Sport" to "TVRISport.id",
        "SportsGrid" to "SportsGrid.us"
    )

    private val wdr = mapOf("Aachen" to "Aachen","Bonn" to "Bonn","Bergisches Land" to "Wuppertal",
        "Dortmund" to "Dortmund","Düsseldorf" to "Dusseldorf","Duisburg" to "Duisburg","Köln" to "Koln",
        "Münsterland" to "Munster","Ostwestfalen" to "Bielefeld","Südwestfalen" to "Siegen","Ruhr" to "Essen")

    internal fun kodiId(id: String?, name: String): String? = when(id) {
        "WDRFernsehen.de" -> wdr[name.removePrefix("WDR ").removeSuffix(" HD")]?.let { "$id@$it" }
        "BRFernsehen.de" -> if (name == "BR Fernsehen Süd HD") "$id@Sud" else null
        "NDRFernsehen.de" -> if (name == "NDR Niedersachsen HD") "$id@Niedersachsen" else null
        "France24.fr" -> null // Language not specified
        "ARTE.de" -> "arte.de"
        "ARTE.fr" -> "arte.fr"
        "ArirangTv.kr" -> "ArirangTV.kr"
        "BILD.de" -> "Bild.de"
        "DeLuxeMusic.de" -> "DeluxeMusic.de"
        "Kika.de" -> "KiKA.de"
        "OE24TV.at" -> "oe24TV.at"
        "OKTO.at" -> "Okto.at"
        "ProTVInternational.ro" -> "PROTVInternational.ro"
        "digi24.ro" -> "Digi24.ro"
        "tvingolstadt.de" -> "TVIngolstadt.de"
        "tvmainfranken.de" -> "TVMainfranken.de"
        else -> id
    }

    private fun parseExtra(file: File, logos: MutableMap<String, String>, add: (String, Source) -> Unit) {
        if (!file.isFile) return
        var id = ""
        file.forEachLine { row ->
            val line = row.trim()
            if (line.startsWith("#EXTINF:")) {
                val name = line.substringAfter(',').trim()
                val raw = tvg.find(line)?.groupValues?.get(1)
                val known = when (file.name) {
                    "public.m3u" -> publicIds[name]
                    "kodi.m3u" -> kodiId(raw,name)
                    else -> raw
                }
                id = known.orEmpty().takeUnless { explicit(line) }.orEmpty()
                val logo = tvgLogo.find(line)?.groupValues?.get(1).orEmpty()
                if (id.isNotBlank() && logo.startsWith("https://") && usable(logo)) logos[id] = logo
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (id.isNotBlank() && usable(line) && line.startsWith("https://") &&
                    (line.contains(".m3u8") || line.contains(".mpd")) && !sensitiveStream("",line)) {
                    add(id, Source(line, freeTv = true))
                }
                id = ""
            }
        }
    }

    fun compile(dir: File, subdivisions: Map<String, String>, cities: Map<String, String>): List<Channel> {
        val blocked = hashSetOf<String>()
        File(dir, "blocklist.json").rows { blocked.add(it.str("channel")) }
        val sources = linkedMapOf<Key, MutableList<Source>>()
        val suspect = hashSetOf<String>()
        val ids = hashSetOf<String>()
        File(dir, "streams.json").rows { row ->
            val id = row.str("channel")
            val url = row.str("url")
            if (id.isBlank() || id in blocked || !usable(url)) return@rows
            if (sensitiveStream(row.str("title"),url)) suspect.add(id)
            val labels = row.list("labels")
            val quality = number.find(row.str("quality"))?.value?.toIntOrNull() ?: 0
            ids.add(id)
            sources.getOrPut(Key(id, row.str("feed"))) { mutableListOf() }.add(
                Source(url, quality, header(row.str("user_agent")), header(row.str("referrer")),
                    "Geo-blocked" in labels, "Not 24/7" in labels)
            )
        }
        // Only accept exact, known IDs. Never use an unrelated regional feed as a backup.
        val extraLogos = hashMapOf<String, String>()
        parseExtra(File(dir, "free.m3u"), extraLogos) { id, source ->
            if (id !in blocked) {
                val key = Key(id, "SD")
                sources.getOrPut(key) { mutableListOf() }.add(source)
                ids.add(id)
            }
        }
        for (file in listOf("nexonic.m3u", "index.m3u", "public.m3u", "kodi.m3u")) {
            parseExtra(File(dir, file), extraLogos) { key, source ->
                val id = key.substringBefore('@')
                val feed = key.substringAfter('@', "SD")
                if (id !in blocked && id.isNotBlank()) {
                    sources.getOrPut(Key(id, feed)) { mutableListOf() }.add(source.copy(freeTv = false))
                    ids.add(id)
                }
            }
        }
        val channels = hashMapOf<String, Meta>()
        File(dir, "channels.json").rows { row ->
            val id = row.str("id")
            if (id !in ids || row.str("closed").isNotEmpty()) return@rows
            val flag = row.get("is_nsfw")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                ?.asBoolean ?: return@rows
            val names = listOf(row.str("name")) + row.list("alt_names")
            val country = row.str("country")
            val cats = row.list("categories")
            if (country.length != 2 || names.first().isBlank()) return@rows
            val display = if (country in setOf("RU", "BY", "KZ", "KG", "UA"))
                names.firstOrNull { cyrillic.containsMatchIn(it) } ?: names.first() else names.first()
            val aliases = names.joinToString(" ")
            channels[id] = Meta(display, aliases, country, cats.ifEmpty { listOf("other") },
                flag || id in suspect || explicit(id + " " + aliases + " " + cats.joinToString()))
        }

        val feeds = hashMapOf<Key, Feed>()
        File(dir, "feeds.json").rows { row ->
            val key = Key(row.str("channel"), row.str("id"))
            if (key !in sources) return@rows
            val areas = row.list("broadcast_area").mapNotNull {
                when {
                    it.startsWith("s/") -> it.drop(2)
                    it.startsWith("ct/") -> cities[it.drop(3)]
                    else -> null
                }
            }.distinct()
            val name = row.str("name")
            if (explicit(name)) suspect.add(key.id)
            feeds[key] = Feed(name, areas, row.list("timezones"))
        }

        val logos = hashMapOf<Key, String>()
        val logoFile = File(dir, "logos.json")
        if (logoFile.isFile) logoFile.rows { row ->
            val id = row.str("channel")
            if (id !in channels || row.str("in_use") != "true") return@rows
            val url = row.str("url")
            if (url.startsWith("https://") && usable(url)) {
                logos[Key(id, row.str("feed"))] = url
            }
        }
        val grouped = linkedMapOf<Key, MutableList<Source>>()
        val details = mutableMapOf<Key, Feed>()
        for ((key, entries) in sources) {
            if (key.id !in channels) continue
            val merged = if (key.version in standard) Key(key.id, "") else key
            for (source in entries) {
                val path = "live-gtrk.smotrim.ru/vgtrk/"
                if ((key.id == "Russia1.ru" || key.id == "Russia24.ru") && merged.version.isEmpty() &&
                    source.url.substringAfter("://").startsWith(path)) {
                    val studio = source.url.substringAfter(path).substringBefore('/')
                    if (studio != "0") {
                        val code = studios[studio] ?: continue
                        val local = Key(key.id, "local-" + studio)
                        val label = when (studio) {
                            "sochi" -> "Сочи"
                            "krasnodar" -> "Краснодар"
                            "yakutsk" -> "Якутск"
                            "samara" -> "Самара"
                            else -> Labels.region(code, code)
                        }
                        details[local] = Feed(label, listOf(code),
                            if (studio == "yakutsk") listOf("Asia/Yakutsk") else emptyList())
                        grouped.getOrPut(local) { mutableListOf() }.add(source)
                        continue
                    }
                }
                if (source.url.startsWith("https://player.smotrim.ru/iframe/")) continue
                grouped.getOrPut(merged) { mutableListOf() }.add(source)
            }
            feeds[key]?.let { if (merged !in details || it.areas.isNotEmpty()) details[merged] = it }
        }
        val sorted = compareBy<Source> { it.geo }.thenBy { it.intermittent }
            .thenBy { !it.url.startsWith("https:") }.thenByDescending { it.height }
        val result = grouped.map { (key, entries) ->
            val meta = channels.getValue(key.id)
            val feed = details[key]
            val variant = if (key.version.isBlank()) "" else " · " + (feed?.name ?: key.version)
            val areas = feed?.areas.orEmpty()
            val restricted = meta.restricted || key.id in suspect
            val images = if (restricted) emptyList() else listOfNotNull(
                logos[key], logos[Key(key.id, "")], logos[Key(key.id, "HD")],
                logos[Key(key.id, "SD")], extraLogos[key.id]
            ).distinct()
            Channel(key.id + (if (variant.isEmpty()) "" else "@" + key.version),
                meta.name + variant, meta.aliases, meta.country,
                if (restricted) listOf("xxx") else meta.categories,
                areas.map { Labels.region(it, subdivisions[it] ?: it) },
                Labels.zones(meta.country, key.version, areas, feed?.zones.orEmpty()),
                restricted, entries.distinctBy { it.url }.sortedWith(sorted).take(64), images)
        }
        return result.sortedWith(compareBy<Channel> { it.country != "RU" }
            .thenBy { priority.indexOf(it.id).takeIf { index -> index >= 0 } ?: 999 }
            .thenBy { "@local-" in it.id }.thenBy { it.name })
    }
}

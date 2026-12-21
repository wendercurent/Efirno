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

    // Individually checked public HLS endpoints. Pin the channel and regional
    // feed, never a signed CDN redirect. The regular metadata checks still apply.
    private val supplemental = listOf(
        Key("KVFTV.fo","HD") to Source("https://play.kringvarp.fo/redirect/uttanlands/_definst_/smil:uttanlands.smil?type=m3u8"),
        Key("CanalSurAndalucia.es","SD") to Source("https://live-24-canalsur.interactvty.pro/9bb0f4edcb8946e79f5017ddca6c02b0/74cdbd1b401a7598ab8f3e9b5652c9909daa60dd4f6f96f28396a3f1cfd926f2.m3u8"),
        Key("OndaCadiz.es","SD") to Source("https://ondacadiztv.es:30443/octv/directo_multi/playlist.m3u8"),
        Key("TVG2.es","SD") to Source("https://crtvg-tvg2.flumotion.cloud/playlist_dvr.m3u8"),
        Key("SolidariaTV.es","SD") to Source("https://stream.visual777.com/hls/out_2000/index.m3u8"),
        Key("SolidariaTV.es","SD") to Source("https://stream.visual777.com/hls/out_3071/index.m3u8"),
        Key("Channel9.au","Sydney") to Source("https://i.mjh.nz/.r/channel-9-nsw.m3u8",geo=true),
        Key("LMN.au","SD") to Source("https://i.mjh.nz/.r/lmn-fast.m3u8",geo=true),
        Key("GOOD.au","SD") to Source("https://c.mjh.nz/good-dot.m3u8"),
        Key("HGTV.nz","SD") to Source("https://i.mjh.nz/.r/sky-hgtv.m3u8",geo=true),
        Key("JuiceTV.nz","SD") to Source("https://i.mjh.nz/.r/mood-1290.m3u8"),
        Key("Firstlight.nz","SD") to Source("https://i.mjh.nz/.r/firstlight.m3u8"),
        Key("ParliamentTV.nz","SD") to Source("https://i.mjh.nz/.r/parliament-tv.m3u8"),
        Key("WairarapaTV.nz","SD") to Source("https://i.mjh.nz/.r/wairarapa-tv.m3u8"),
        Key("WhakaataMaori.nz","SD") to Source("https://i.mjh.nz/.r/maori-tv.m3u8",geo=true),
        // Heights below are observed video renditions, not a guaranteed maximum.
        // LaQuay/TDTChannels — public endpoints matched to the main feed only.
        Key("AlcarriaTV.es","SD") to Source("https://cls.alcarria.tv/live/alcarriatv-livestream.m3u8", 720),
        Key("CanalSur2.es","SD") to Source("https://rtva-channel22.flumotion.cloud/playlist.m3u8", 720),
        Key("DistritoTV.es","SD") to Source("https://live.emitstream.com/hls/3mn7wpcv7hbmxmdzaxap/master.m3u8", 720),
        Key("FuerteventuraTV.es","SD") to Source("https://live.lancelot.tv/directo/fuerteventura.television/index.m3u8", 1080),
        Key("PieraTV.es","SD") to Source("https://5d776b1861da1.streamlock.net/piera/smil:piera.smil/playlist.m3u8", 1080),
        Key("TG7.es","SD") to Source("https://flu-01.hucame.es/TG7/index.fmp4.m3u8", 1080),
        Key("TV3.es","SD") to Source("https://directes-tv-int-dev.3catdirectes.cat/live-content/tv3-uhd-cmaf/master.m3u8", 540),
        Key("TVMCordoba.es","SD") to Source("https://d16pwlnz9msuji.cloudfront.net/wct-dad9c712-1c61-4a61-aeee-8be9f5c9e6e9/continuous/8fbfd2f5-30c2-4d48-a24e-73f5d35ba491/index.m3u8", 480),
        Key("Teleganes.es","SD") to Source("https://live.emitstream.com/hls/5z6oj7ziwxzfnj78vg2m/master.m3u8", 720),
        // Nanobuo/iptv-italia — public endpoints matched to the main feed only.
        Key("AntennaSud.it","SD") to Source("https://live-antennasud.cdn.netrw.it/antennasud/hls/ccr/antennasud/master.m3u8", 1080),
        Key("AntennaSudExtra.it","SD") to Source("https://live-antennasud.cdn.netrw.it/antennasud/hls/ccr/extra/master.m3u8", 720),
        Key("CompanyTV.it","SD") to Source("https://company.fluid.stream/CompanyTV/smil:Company_ALL.smil/playlist.m3u8", 720),
        Key("GRPVERATV.it","SD") to Source("https://webstream.multistream.it/memfs/a3195c96-f884-4c74-924f-2648814fc0b5.m3u8", 720),
        Key("LabTV.it","SD") to Source("https://customer-yzibk50951uq418a.cloudflarestream.com/a58893dee4b9922a75e41b4ec4243f84/manifest/video.m3u8", 1080),
        Key("LazioTV.it","SD") to Source("https://5f11919dca3bd.streamlock.net/laziotv/laziotv/playlist.m3u8", 1080),
        Key("MotoriTV.it","SD") to Source("https://64b16f23efbee.streamlock.net/servizio01/servizio01/playlist.m3u8", 720),
        Key("OndaNovaraTV.it","SD") to Source("https://585b674743bbb.streamlock.net/9006/9006/playlist.m3u8", 720),
        Key("RTCQuartaRete.it","SD") to Source("https://msh0232.stream.seeweb.it/live/stream00.sdp/playlist.m3u8", 1080),
        Key("Radio51TV.it","SD") to Source("https://59d7d6f47d7fc.streamlock.net/canale51/canale51/chunklist_w1193883900.m3u8", 720),
        Key("RadioBirikinaTV.it","SD") to Source("https://tvd-bk.fluid.stream/RadioBirikinaTV/livestream/chunklist_w84398277.m3u8", 720),
        Key("RadioBrunoTV.it","SD") to Source("https://router.xdevel.com/video0s975758-473/stream/playlist.m3u8", 720),
        Key("RadioNorbaTV.it","SD") to Source("https://router.xdevel.com/video0s975885-462/stream/playlist_dvr.m3u8", 1080),
        Key("RadioPiterPanTV.it","SD") to Source("https://tvd-piter.fluid.stream/RadioPiterpanTV/livestream/chunklist_w1866496033.m3u8", 720),
        Key("RadioZeta.it","SD") to Source("https://dd782ed59e2a4e86aabf6fc508674b59.msvdn.net/live/S9346184/XEx1LqlYbNic/playlist.m3u8", 1080),
        Key("Radiofreccia.it","SD") to Source("https://dd782ed59e2a4e86aabf6fc508674b59.msvdn.net/live/S3160845/0tuSetc8UFkF/playlist.m3u8", 1080),
        Key("Rete8Sport.it","SD") to Source("https://64b16f23efbee.streamlock.net/rete8sport/rete8sport/playlist.m3u8", 1080),
        Key("RossiniTV.it","SD") to Source("https://stream.rossinitv.it/memfs/3bca4ad7-adfc-4610-ac0e-e826743ddc57.m3u8", 720),
        Key("SienaTV.it","SD") to Source("https://router.xdevel.com/video0s976727-1441/stream/playlist.m3u8", 1080),
        Key("TCFTV.it","SD") to Source("https://stream10.xdevel.com/video1s977294-1864/stream/playlist.m3u8", 720),
        Key("TVL.it","SD") to Source("https://oj7lnw79lg82-hls-live.mariatvcdn.it/mariatvcdn/70564e1c6884c007c76f0c128d679eed.sdp/playlist.m3u8", 720),
        Key("TVPrato.it","SD") to Source("https://live.mariatvcdn.com/tvprato/2db0dd5674586686a867ec52c3aa8e06.sdp/mono.m3u8", 1080),
        Key("TeleGenova.it","SD") to Source("https://64b16f23efbee.streamlock.net/telegenova/telegenova/playlist.m3u8", 576),
        Key("TelecityPiemonte.it","SD") to Source("https://64b16f23efbee.streamlock.net/telecitypiemonte/telecitypiemonte/playlist.m3u8", 1080),
        Key("TelecityValledAosta.it","SD") to Source("https://64b16f23efbee.streamlock.net/telecityvda/telecityvda/playlist.m3u8", 1080),
        Key("Telecupole.it","SD") to Source("https://load-balancer.azotosolutions.com/cdnedge40/telecupole/playlist.m3u8", 720),
        Key("VeraTV.it","SD") to Source("https://cdn9.streamshow.it/cloud-veratv/veratv/playlist.m3u8", 720),
        Key("VideoMediterraneo.it","SD") to Source("https://bfbe5f347ac4424faf719dda285bc39e.msvdn.net/live/S54897858/4gWO7tTzpK3N/playlist.m3u8", 1080),
        Key("Videonovara.it","SD") to Source("https://ed04.top-ix.org/avtvlive/videonovara/streaming/playlist.m3u8", 1080),
        // ngrch/iptv — public endpoints matched to the main feed only.
        Key("360News.ru","SD") to Source("https://cdn-evacoder-tv.facecast.io/evacoder_hls_hi/UBZfFgtKB1JwTwoDERNQVGGs/2.m3u8", 360),
        Key("Almaznyykray.ru","SD") to Source("https://stream.almaz-media.tv/hls/playlist.m3u8", 360),
        Key("Astrahan24.ru","SD") to Source("https://streaming.astrakhan.ru/astrakhan24/index.m3u8", 360),
        Key("Channel12.ru","SD") to Source("https://12channel.bonus-tv.ru/cdn/omskchannel/playlist.m3u8", 1080),
        Key("Don24.ru","SD") to Source("https://donmedia.bonus-tv.ru/cdn/donmedia/index.m3u8", 1080),
        Key("FONMusic.ru","SD") to Source("https://cdn-01.bonus-tv.ru/tntmusic/index.m3u8", 1080),
        Key("FONMusic.ru","SD") to Source("https://tntm.mediacdn.ru/cdn/tntmusic/index.m3u8", 1080),
        Key("JoyCook.ru","SD") to Source("https://stitch.teletarget.ru/peerstv/joycook/index.m3u8", 1080),
        Key("KinoSezon.ru","SD") to Source("https://stitch.teletarget.ru/vintera/movieseason/index.m3u8", 1080),
        Key("LenTV24.ru","SD") to Source("https://stream.smotrim.ru/hls/lentv24/playlist_5.m3u8", 1080),
        Key("Luxury.ru","SD") to Source("https://s1.tv-nano.com/Luxury_rec/video.m3u8", 1080),
        Key("Mir.ru","SD") to Source("https://hls-mirtv.cdnvideo.ru/mirtv-parampublish/mirtv_2500/playlist.m3u8", 1080),
        Key("MovieClassic.ru","SD") to Source("https://stitch.teletarget.ru/vintera/movieclassic/index.m3u8", 720),
        Key("NTV.ru","SD") to Source("https://cdn.ntv.ru/ntv-msk_hd/index.m3u8", 360),
        Key("NTV.ru","SD") to Source("https://cdn.ntv.ru/ntv0/index.m3u8", 360),
        Key("NTVHit.ru","SD") to Source("https://cdn.ntv.ru/th_hit/index.m3u8", 360),
        Key("NTVSeries.ru","SD") to Source("https://cdn.ntv.ru/th_serial/index.m3u8", 360),
        Key("NTVStilzhizn.ru","SD") to Source("https://cdn.ntv.ru/th_style/index.m3u8", 360),
        Key("Prosveshchenie.ru","SD") to Source("https://cdn-01.bonus-tv.ru/prosveschenie_edge/index.m3u8", 576),
        Key("ShansonTV.ru","SD") to Source("https://hls-shansontv.cdnvideo.ru/shansontv/shansontv-sd.smil/index.m3u8", 404),
        Key("Sochi24.ru","SD") to Source("https://serv30.vintera.tv/sochi/sochi24_tv/playlist.m3u8", 720),
        Key("Tamyr.ru","SD") to Source("https://bsttv.bonus-tv.ru/cdn/tamyr/index.m3u8", 576),
        Key("Vetta24.ru","SD") to Source("https://serv24.vintera.tv/vetta/vetta_office/playlist.m3u8", 480),
        Key("VmesteRF.ru","SD") to Source("https://cdn-01.bonus-tv.ru/vmesterf/index.m3u8", 1080),
        Key("ZvezdaPlus.ru","SD") to Source("https://tvzvezda.bonus-tv.ru/cdn/zvezdaplus/index.m3u8", 1080),
        Key("TotalmusicConcerts.uk","SD") to Source("https://cdn.global.elektamedia.com/live/c7eds/Totalmusic_Concerts/SA_LIVE_hls_enc/master.m3u8", 1080),
        Key("TotalmusicDance.uk","SD") to Source("https://cdn.global.elektamedia.com/live/c7eds/Totalmusic_Dance/SA_LIVE_hls_enc/master.m3u8", 1080),
    )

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
        for ((key,source) in supplemental) {
            if (key.id in blocked || !usable(source.url) || sensitiveStream("",source.url)) continue
            sources.getOrPut(key) { mutableListOf() }.add(source)
            ids.add(key.id)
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

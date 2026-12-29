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

    internal val international = linkedMapOf(
        "atlas.m3u" to "https://broadcastatlas.com/data/playlists/world.m3u",
        "doubo.m3u" to "https://raw.githubusercontent.com/streamline-iptv/iptv-playlists/dist/index.m3u",
        "nexus.m3u" to "https://dearbulut.github.io/iptv/playlists/online.m3u"
    )
    private val additionalGenres = mapOf(
        "Arkhyz24.ru" to listOf("news"),
        "Bober.ru" to listOf("lifestyle"),
        "BigAsia.ru" to listOf("culture", "documentary"),
        "VmesteRF.ru" to listOf("legislative"),
        "ZhivayaPlaneta.ru" to listOf("documentary"),
        "ZagorodnayaZhizn.ru" to listOf("lifestyle"),
        "ZooTV.ru" to listOf("documentary"),
        "Pobeda.ru" to listOf("movies", "documentary"),
        "ProLyubov.ru" to listOf("movies", "series"),
        "Prodvizhenie.ru" to listOf("entertainment"),
        "Prosveshchenie.ru" to listOf("education"),
        "Sarafan.ru" to listOf("comedy"),
        "T24.ru" to listOf("science"),
        "TBN.ru" to listOf("religious"),
        "Tonus.ru" to listOf("lifestyle"),
        "ShayanTV.ru" to listOf("kids"),
        "Smotrim100Serial.ru" to listOf("series")
    )
    // Exact feed IDs only. Do not pass national IDs to regional or timeshifted feeds.
    private val additionalGuideIds = mapOf(
        "Channel10.ru" to " [xmltv=10KanalNovokuzneck.ru] [xmltv=10kanal-novokuzneck]",
        "Channel12.ru" to " [xmltv=12KanalOmsk.ru] [xmltv=12-omsk]",
        "Channel4.ru" to " [xmltv=4KanalEkaterinburg.ru] [xmltv=4kanal-piatnica]",
        "AISTTV.ru" to " [xmltv=AistTVIrkutsk.ru] [xmltv=aist]",
        "Domashniy.ru" to " [xmltv=Domashnij.ru] [xmltv=domashny]",
        "Enisey.ru" to " [xmltv=Enisej.ru] [xmltv=enisey-region]",
        "Gorodskoytelekanal.ru" to " [xmltv=GorodskojTelekanalJaroslavl.ru] [xmltv=gorodskoy-yaroslavl]",
        "Channel16.ru" to " [xmltv=Kanal16.ru] [xmltv=k16-sarov]",
        "OTVPrim.ru" to " [xmltv=OTVVladivostok.ru] [xmltv=otv-primorie]",
        "S1.ru" to " [xmltv=S1Surgut.ru] [xmltv=s1-surgut]",
        "SvoyoTV.ru" to " [xmltv=SvoeTVStavropol.ru] [xmltv=svoyo-tv-stavropol]",
        "Dagestan.ru" to " [xmltv=RGVKDagestan.ru] [xmltv=rgvk-dagestan]",
        "SmileTV.ru" to " [xmltv=SmailikTV.ru] [xmltv=smaylik-tv]",
        "Smotrim100k1.ru" to " [xmltv=Smotrim100Kodnomu.ru] [xmltv=smotrim-100-k-odnomu]",
        "TVK.ru" to " [xmltv=TVKKrasnoyarsk.ru] [xmltv=tvk-krasnoyarsk]",
        "TKR.ru" to " [xmltv=TKRRyazan.ru] [xmltv=trk-ryazan]",
        "TelekanalKrasnodar.ru" to " [xmltv=Krasnodar.ru] [xmltv=krasnodar]",
        "KurajTV.ru" to " [xmltv=Kuraj.ru] [xmltv=kuraj]",
        "RTDocumentary.ru@Russian" to " [xmltv=rtd-ru]",
        "TVBRICSRussian.ru" to " [xmltv=TVBRICS.ru] [xmltv=tv-brics]",
        "UgraTV.ru" to " [xmltv=yugra]",
        "ExtremeSportsChannel.ru" to " [xmltv=extreme-sports-ru]",
        "OkkoFutbol.ru" to " [xmltv=OkkoFootball.ru] [xmltv=okko-football]"
    )
    private val countryTag = Regex("tvg-country=\"([A-Za-z]{2})\"")
    internal val transient = Regex(
        """(?i)eyJ[\w-]+\.|[?&/;](?:[\w.-]*token|[\w.-]*auth[\w.-]*|hdnt[ls]|(?:api[_-]?)?key|""" +
            """pass(?:word)?|secret|signature|sign|ticket|session(?:id)?|admin|account|user(?:name)?|""" +
            """[\w.-]*uuid|(?:ads\.)?device_?id|advertisingid|rdid)="""
    )

    private fun parseExtra(file: File, logos: MutableMap<String, String>, add: (String, Source) -> Unit) {
        if (!file.isFile) return
        val world = file.name in international
        if (world && file.bufferedReader().use { it.readLine()?.startsWith("#EXTM3U") } != true) return
        var id = ""
        var geo = false
        var intermittent = false
        var image = ""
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
                if (world) {
                    val tag = countryTag.find(line)?.groupValues?.get(1)
                    if ('.' !in id || tag != null && !id.substringBefore('@').endsWith(".$tag",true)) id = ""
                    geo = line.contains("[Geo-blocked]",true)
                    intermittent = line.contains("[Not 24/7]",true)
                }
                image = tvgLogo.find(line)?.groupValues?.get(1).orEmpty()
            } else if (world && (line.startsWith("#KODIPROP",true) || line.startsWith("#EXTVLCOPT",true) ||
                    line.startsWith("#EXTHTTP",true) || line.startsWith("#EXT-X-KEY",true))) {
                id = ""
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (id.isNotBlank() && usable(line) && line.startsWith("https://") &&
                    (line.contains(".m3u8") || line.contains(".mpd")) && !sensitiveStream("",line)) {
                    if (!world || !transient.containsMatchIn(line)) {
                        if (image.startsWith("https://") && usable(image) && !transient.containsMatchIn(image) &&
                            (!world || id !in logos)) logos[id] = image
                        add(id, Source(line, geo = geo, intermittent = intermittent, freeTv = true))
                    }
                }
                id = ""
            }
        }
    }

    // Individually checked public HLS endpoints. Pin the channel and regional
    // feed, never a signed CDN redirect. The regular metadata checks still apply.
    private val supplemental = listOf(
        // Grenada Broadcasting Network, canonical adaptive playlist from live.gbn.gd.
        Key("GBNTV.gd","SD") to Source("https://pub-73b7045b4de244a18ddddec828c5bedc.r2.dev/master.m3u8",720),
        // Teleonline, matched via the broadcaster's own website.
        Key("V2BeatTV.bg","SD") to Source("https://abr.de1se01.v2beat.live/playlist.m3u8",720),
        Key("Portalfoxmix.cl","SD") to Source("https://panel.tvstream.cl:1936/8040/8040/playlist.m3u8",720),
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
        // Official Russian broadcaster players, including a low-bandwidth option for Surgut.
        Key("86.ru","SD") to Source("https://sitv.ru/hls/s86512.m3u8", 360),
        Key("KaleidoscopeTV.ru","SD") to Source("https://serv25.vintera.tv/kaleidoscop/kaleidoscop_sd/playlist.m3u8", 576),
        Key("MaturTV.ru","SD") to Source("https://public.streaming.matur-tv.ru/hls/h264_aac/stream.m3u8", 1080),
        Key("S1.ru","SD") to Source("https://sitv.ru/hls/stv512.m3u8", 360),
        Key("ShayanTV.ru","SD") to Source("https://shayanlive.mediacdn.ru/cdn/shayan/playlist.m3u8", 1080),
        Key("SochiLive.ru","HD") to Source("https://serv30.vintera.tv:443/sochilive_site/sochi_stream/playlist.m3u8", 720),
        Key("TBN.ru","SD") to Source("https://5d23269b3ec0c.streamlock.net:443/WEB_TBN/ngrp:TBN.stream-adaptive/playlist.m3u8", 720),
        Key("TKR.ru","SD") to Source("https://live-tkr.cdnvideo.ru/tkr/tkr.sdp/playlist.m3u8", 720),
        // M3U.CL regional and university listings. Keep the public playlist attribution.
        Key("CanalSurPatagonia.cl","SD") to Source("https://v2.tustreaming.cl/fmarcoirirs/index.m3u8?PlaylistM3UCL", 720),
        Key("ElRadar.cl","SD") to Source("https://panel.tvstream.cl:1936/xzfsepkbtx/xzfsepkbtx/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("ExprezionTV.cl","SD") to Source("https://stream2.blserver.cl/hls/expreziontv3/index.m3u8?PlaylistM3UCL", 1080),
        Key("MaderoTV.cl","SD") to Source("https://v1.tustreaming.cl/maderoantofagasta/index.m3u8?PlaylistM3UCL", 1080),
        Key("Maulevision.cl","SD") to Source("https://v2.tustreaming.cl/maulevisiontv/index.m3u8?PlaylistM3UCL", 1080),
        Key("PudahuelTV.cl","SD") to Source("https://panel.tvstream.cl:1936/8000/8000/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("RTV.cl","SD") to Source("https://origin-us.streaminghd.cl/rtv/rtv/playlist.m3u8?PlaylistM3UCL", 720),
        Key("RedVisionTelevision.cl","SD") to Source("https://tls-cl.cdnz.cl/livertv/live/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("TVElqui.cl","SD") to Source("https://panel.tvstream.cl:1936/campu/campu/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("TVM.cl","SD") to Source("https://origin.skarnetchile.com:8081/tvm-hd/index.m3u8?PlaylistM3UCL", 1080),
        Key("TVQuintaRegion.cl","SD") to Source("https://stmv7.voxtvhd.com.br/tvquintaregion/tvquintaregion/playlist.m3u8?PlaylistM3UCL", 720),
        Key("TVUCT.cl","SD") to Source("https://unlimited2-cl-isp.dps.live/uct/uct.smil/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("UESTV.cl","SD") to Source("https://stream-hls.castr.net/627c69e631b96a3b9b99c2db/live_14ff24d0ed9911f0bad5c55033ee00d0/rewind-3600.m3u8?PlaylistM3UCL", 1080),
        Key("UTalcaTV.cl","SD") to Source("https://unlimited1-cl-isp.dps.live/campustv/campustv.smil/playlist.m3u8?PlaylistM3UCL", 1080),
        Key("VLTV.cl","SD") to Source("https://andromeda2.trapemn.tv:1936/regionales/vltv.stream/playlist.m3u8?PlaylistM3UCL", 720),
        Key("ZoomTecnologicoPlus.cl","SD") to Source("https://vivo.cdnvid.com/zoomtecnologico.m3u8?PlaylistM3UCL", 720),
        // TDTChannels local stations.
        Key("ArabiTVYecla.es","SD") to Source("https://servidor.islahostingla.com:3548/live/arabitvlive.m3u8", 1080),
        Key("Onda15TV.es","SD") to Source("https://cloudvideo.servers10.com:8081/8034/index.m3u8", 720),
        Key("TVHellin.es","SD") to Source("https://5940924978228.streamlock.net/directohellin/directohellin/playlist.m3u8", 1080),
        // Broadcast Atlas official streams. ABC News belongs only to the Sydney feed.
        Key("ABCNews.au","Sydney") to Source("https://abc-news-dmd-streams-1.akamaized.net/out/v1/abc83881886746b0802dc3e7ca2bc792/index.m3u8", 720),
        Key("CNNIndonesia.id","SD") to Source("https://live.cnnindonesia.com/livecnn/smil:cnntv/chunklist.m3u8", 720),
        Key("PamirTV.ca","SD") to Source("https://live.stream.cdn.pamirtv.com/ptv/d0dbe915091d400bd8ee7f27f0791303.sdp/index.m3u8", 1080),
        Key("TVDen.tr","SD") to Source("https://canli.tvden.com.tr/hls/live.m3u8", 468),
        Key("YerkirMedia.am","SD") to Source("https://yerkirmedia.am/yerkirmedia/live.m3u8", 1080),
    )

    // An unnamed stream is never sufficient. Local metadata is pinned to BOTH the
    // exact public address and title. Reassignment to an upstream ID takes precedence.
    private data class Edition(val id: String, val title: String, val genre: String)
    private val editionId = Regex("""(?:Pluto-[a-f0-9]{24}|(?:Samsung|Vizio|Rakuten|Sofast|Xumo|Stirr|Tubi)-[a-f0-9]{16})\.[a-z]{2}""")
    internal fun isEdition(id: String) = editionId.matches(id)
    private fun reviewed(lines: List<String>): Map<String, Edition> {
        val result = hashMapOf<String, Edition>()
        val ids = hashSetOf<String>()
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val fields = line.split('\t')
            if (fields.size != 5) continue
            val (id,title,genre,flag,url) = fields
            if (flag != "false" || title.isBlank() || genre.isBlank() || !isEdition(id) ||
                !url.startsWith("https://") || !url.endsWith(".m3u8") || '?' in url || '#' in url ||
                !usable(url) || transient.containsMatchIn(url) || sensitiveStream("$title $genre",url)) continue
            if (id.startsWith("Pluto-") && url != "https://jmp2.uk/plu-" + id.substringAfter('-').substringBefore('.') + ".m3u8") continue
            require(ids.add(id) && url !in result) { "Duplicate edition $id" }
            result[url] = Edition(id,title,genre)
        }
        return result
    }

    fun compile(dir: File, subdivisions: Map<String, String>, cities: Map<String, String>,
                editionLines: List<String> = emptyList(), fastLines: Sequence<String>? = null): List<Channel> {
        val blocked = hashSetOf<String>()
        File(dir, "blocklist.json").rows { blocked.add(it.str("channel")) }
        val sources = linkedMapOf<Key, MutableList<Source>>()
        val suspect = hashSetOf<String>()
        val ids = hashSetOf<String>()
        val approved = reviewed(editionLines)
        val pinnedTitles = approved.values.mapTo(hashSetOf()) { it.title.lowercase() }
        val unassigned = linkedMapOf<Edition, Source>()
        val assigned = hashSetOf<String>()
        File(dir, "streams.json").rows { row ->
            val id = row.str("channel")
            val url = row.str("url")
            if (id.isBlank()) {
                val edition = approved[url] ?: return@rows
                if (row.get("channel")?.isJsonNull == true && edition.id !in blocked &&
                    row.str("title") == edition.title && row.str("feed").isBlank() &&
                    row.str("referrer").isBlank() && row.str("user_agent").isBlank()) {
                    val labels = row.list("labels")
                    unassigned[edition] = Source(url, number.find(row.str("quality"))?.value?.toIntOrNull() ?: 0,
                        geo = edition.id.startsWith("Pluto-") || "Geo-blocked" in labels,
                        intermittent = "Not 24/7" in labels)
                }
                return@rows
            }
            assigned.add(url)
            if (id in blocked || !usable(url)) return@rows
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
        // A new directory may repeat an existing URL under a less specific ID.
        // Retain the original feed even if that ID is hidden or blocked.
        sources.values.forEach { group -> group.forEach { assigned.add(it.url) } }
        val additions = linkedMapOf<Key, MutableList<Source>>()
        for (file in international.keys) {
            parseExtra(File(dir,file),extraLogos) { raw, source ->
                val key = Key(raw.substringBefore('@'),raw.substringAfter('@',"SD"))
                if (key.id !in blocked && key.id.isNotBlank() && source.url !in assigned && source.url !in approved) {
                    additions.getOrPut(key) { mutableListOf() }.add(source.copy(freeTv = false))
                    ids.add(key.id)
                }
            }
        }
        val reservedNames = hashSetOf<Pair<String,String>>()
        val channels = hashMapOf<String, Meta>()
        File(dir, "channels.json").rows { row ->
            val id = row.str("id")
            if (unassigned.isNotEmpty()) {
                val country = row.str("country")
                for (name in row.list("alt_names") + row.str("name")) {
                    val normalized = name.lowercase()
                    if (normalized in pinnedTitles) reservedNames.add(country to normalized)
                }
            }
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
            channels[id] = Meta(display, aliases, country, if (cats.isEmpty() || cats == listOf("other")) additionalGenres[id] ?: listOf("other") else cats,
                flag || id in suspect || explicit(id + " " + aliases + " " + cats.joinToString()))
        }

        for ((edition, source) in unassigned) {
            val country = edition.id.substringAfterLast('.').uppercase()
            if (source.url in assigned || edition.id in channels ||
                !reservedNames.add(country to edition.title.lowercase())) continue
            val platform = edition.id.substringBefore('-')
            channels[edition.id] = Meta(edition.title, "$platform TV", country, listOf(edition.genre), false)
            sources[Key(edition.id,"SD")] = mutableListOf(source)
        }

        val feeds = hashMapOf<Key, Feed>()
        val standardFeeds = hashMapOf<String,Key>()
        File(dir, "feeds.json").rows { row ->
            val key = Key(row.str("channel"), row.str("id"))
            // Some indexes omit @HD on channels whose only national feed is HD.
            // Never use a language or city feed to fill that gap.
            if (key.version in standard && Key(key.id,"SD") in additions) standardFeeds[key.id] = key
            else if (key !in sources && key !in additions) return@rows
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

        for ((key, group) in additions) {
            val meta = channels[key.id] ?: continue
            if (meta.restricted || key.id in suspect) continue
            val destination = when {
                key in feeds || key in sources -> key
                key.version == "SD" -> standardFeeds[key.id] ?: continue
                else -> continue
            }
            for (source in group) if (assigned.add(source.url)) {
                sources.getOrPut(destination) { mutableListOf() }.add(source)
            }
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
            val id = key.id + (if (variant.isEmpty()) "" else "@" + key.version)
            Channel(id, meta.name + variant, meta.aliases + additionalGuideIds[id].orEmpty(), meta.country,
                if (restricted) listOf("xxx") else meta.categories,
                areas.map { Labels.region(it, subdivisions[it] ?: it) },
                Labels.zones(meta.country, key.version, areas, feed?.zones.orEmpty()),
                restricted, entries.distinctBy { it.url }.sortedWith(sorted).take(64), images)
        }
        val all = if (fastLines == null) result else FastChannels.merge(result, fastLines, blocked, assigned)
        return order(all)
    }

    internal fun order(channels: List<Channel>) = channels.sortedWith(compareBy<Channel> { it.country != "RU" }
            .thenBy { priority.indexOf(it.id).takeIf { index -> index >= 0 } ?: 999 }
            .thenBy { "@local-" in it.id }.thenBy { it.name })
}

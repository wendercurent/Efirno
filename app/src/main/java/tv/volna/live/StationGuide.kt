package tv.volna.live

/** Provider-local IDs. Even numeric IDs are valid only in this exact file. */
internal object StationGuide {
    private const val MJH = "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/"
    private const val BUDDY = "https://raw.githubusercontent.com/BuddyChewChew/"
    private const val FREE = "https://free-epg.de/api/epg/"
    const val TUBI = BUDDY + "app-m3u-generator/main/playlists/tubi_epg.xml"
    private const val XUMO = BUDDY + "xumo-playlist-generator/main/playlists/xumo_epg.xml.gz"

    const val TV_EPG = "https://raw.githubusercontent.com/mosesmrima/tv-epg/data/guide.xml.gz"
    // This export can contain several overlapping grids or a single placeholder under the same ID.
    // Only the reviewed, unambiguous feeds are used. Do not strip edition suffixes here.
    private val tvEpg = listOf(
        "3ABNEnglish.us", "AmericasVoice.us", "DreamWorksChannelAsia.us", "WPLG101.us", "Bounce.us",
        "ABCKids.au", "AbaiTV.kz", "Balapan.kz", "ACTV.be", "AdaTV.cy", "AnjanTV.in", "Antena7.do",
        "Avers.ua", "CrimePlusInvestigationCEE.uk", "Kanal7Avrupa.tr", "MovifyKino.lv", "RealMadridTVEnglish.es",
        "TVUFOP.br", "OmanSportsTV.om", "OmanTVCultural.om",
        "AlkassOne.qa", "AlkassTwo.qa", "AlkassThree.qa", "AlkassFour.qa", "AlkassSix.qa",
        "Aflam.sa", "AlHadath.sa", "AsharqDiscovery.sa", "AsharqDocumentary.sa", "BabAlHara.sa", "Fairuz.sa",
        "MBCMasrDrama.sa", "MBCPlusDrama.sa", "Maraya.sa", "MoviesAction.sa", "MoviesThriller.sa", "RotanaDrama.sa"
    )

    // A shared file uses the country suffix of each pinned catalogue ID.
    class Feed(private val country: String?, val url: String, val ids: Map<String, String>) {
        private val markets = if (country != null) setOf(country) else
            ids.values.mapTo(hashSetOf()) { it.substringAfterLast('.').uppercase() }
        fun serves(code: String) = code in markets
        fun accepts(ch: Channel) = if (country != null) ch.country == country
            else ch.id.endsWith("." + ch.country.lowercase())
    }

    private val byUrl = buildList<Feed> {
        add(Feed(null, TV_EPG, tvEpg.associateWith { it }))
        add(Feed("CN", "https://laobaiepg.laobaitv.net/guide.xml.gz", mapOf(
            "cgtneyu" to "CGTNRussian.cn", "chcjiatingdianying" to "CHCHomeTheater.cn",
            "jiangsuchengshi" to "JiangsuCityChannel.cn", "jiangsuzongyi" to "JiangsuVarietyChannel.cn",
            "guizhouweishi" to "GuizhouTV.cn", "heilongjiangweishi" to "HeilongjiangTV.cn",
            "jiangxiweishi" to "JiangxiTV.cn", "liaoningweishi" to "LiaoningTV.cn",
            "tianjinweishi" to "TianjinTV.cn", "liyuan" to "LiyuanTV.cn"
        )))
        add(Feed("AU", MJH + "au/all/epg.xml.gz", mapOf(
            "mjh-channel-9-qld" to "Channel9.au@Brisbane",
            "mjh-channel-9-sa" to "Channel9.au@Adelaide",
            "mjh-channel-9-wa" to "Channel9.au@Perth",
            "mjh-channel-9-nsw" to "Channel9.au@Sydney",
            "mjh-gem-nsw" to "9Gem.au@Sydney", "mjh-go-nsw" to "9Go.au@Sydney",
            "mjh-life-nsw" to "9Life.au@Sydney"
        )))
        add(Feed("US", MJH + "PBS/all.xml.gz", mapOf(
            "KETS" to "PBS.us@KETS", "KHET" to "PBS.us@KHET", "KMOS" to "PBS.us@KMOSTV",
            "KQED" to "PBS.us@KQED", "KUON" to "PBS.us@KUONTV", "KVIE" to "PBS.us@KVIE",
            "WNJT" to "PBS.us@WNJT"
        )))
        add(Feed("US", XUMO, mapOf(
            "99951256" to "Xumo-527b3df661930200.us", "99951259" to "Xumo-9e415c7e0e72303d.us",
            "99951257" to "Xumo-d471a4619b3a8dd6.us", "99951221" to "Xumo-3b88fed9cec532e8.us",
            "99951247" to "Xumo-b2062cb974cda6bf.us", "99991650" to "Xumo-587daa669da49c4b.us",
            "99951255" to "Xumo-fd2801485162ce21.us"
        )))
        add(Feed("US", TUBI, mapOf(
            "400000074" to "Fast-61b12c8163ca847d.us", "400000095" to "Fast-695aae36f1a9260f.us",
            "715949" to "Fast-aa76f7de76944422.us", "613683" to "Fast-c387aba256554418.us",
            "715951" to "Fast-9f5c8b7e5b98ea21.us", "400000083" to "Fast-983c9c5336bb1cd2.us",
            "715952" to "Fast-21e847b3c687f864.us", "400000073" to "Fast-07a5279b73864229.us",
            "715946" to "Fast-226d75598b58ad31.us", "400000302" to "Fast-cbc6939affe8c124.us",
            "715938" to "Fast-01f523de6fedbb3a.us", "400000066" to "Fast-0bda2be37b535ed7.us",
            "400000300" to "Fast-90d690b71a42d0ba.us", "400000068" to "Fast-e65ae431b547d566.us"
        )))

        // FreeEPG also includes unrelated stations, generic placeholders and reused local numbers.
        // List only the reviewed records. Never match a bare name across country files.
        fun free(country: String, vararg targets: String, aliases: Map<String, String> = emptyMap()) {
            val url = FREE + country.lowercase() + ".xml.gz"
            add(Feed(country, url, targets.associateWith { it } + aliases))
        }
        free("AE", aliases = mapOf("alyawm.ae" to "AlYawm.ae", "dubaione.ae" to "DubaiOne.ae",
            "dubaitv.ae" to "DubaiTV.ae", "osnyahala.ae" to "OSNYahala.ae"))
        free("AT", "R9.at", "LandleTV.at")
        free("AZ", aliases = mapOf("anewz.az" to "AnewZTV.az", "arb24.az" to "ARB24.az",
            "bakutv.az" to "BakuTV.az", "realtv.az" to "RealTV.az"))
        free("BE", "KanaalZ.be")
        free("CA", "CPACFrench.ca", "NTVPlus.ca", aliases = mapOf("StingrayStarGaze.ca" to "StingrayStargaze.ca"))
        free("CR", "Canal8.cr", "FUTV.cr", "AgrotendenciaTV.cr")
        free("CU", aliases = mapOf("cubavision.cu" to "Cubavision.cu"))
        free("CZ", aliases = mapOf("TVBARRANDOV.cz" to "TVBarrandov.cz"))
        free("DO", aliases = mapOf("Telecentro.dr" to "Telecentro.do", "Telemicro.dr" to "Telemicro.do",
            "TeleUniverso.dr" to "Teleuniverso.do", "CDN.dr" to "CDN.do"))
        free("DZ", aliases = mapOf("echorouktv.dz" to "EchoroukTV.dz"))
        free("EC", "RTS.ec", "Teleamazonas.ec", "Gamavision.ec", "OromarTV.ec", "EcuadorTV.ec", "RTU.ec")
        free("FI", "YleTV1.fi", "YleTV2.fi", "MTV3.fi", "Nelonen.fi", "YleTeemaFem.fi", "Liv.fi",
            "Jim.fi", "Hero.fi", "KotiTV.fi")
        free("FR", "ParisPremiere.fr", aliases = mapOf("PLANETE+CRIME.fr" to "PlanetePlusCrime.fr",
            "PLANETE+AVENTURE.fr" to "PlanetePlusAventure.fr", "teleTOONplus.fr" to "TeletoonPlus.fr",
            "PIWI+.fr" to "PiwiPlus.fr"))
        free("GE", aliases = mapOf("პოსTV.ge" to "PosTV.ge", "SetantaSports+.ge" to "SetantaSportsPlusGeorgia.ge"))
        free("GR", "KontraChannel.gr")
        free("HR", "SBTV.hr", "LibertasTV.hr")
        free("HU", "InvestigationDiscovery.hu")
        free("ID", "GalaxyPremium.id")
        free("IL", aliases = mapOf("5SPORT4K.il" to "5Sport4K.il"))
        free("JM", "TVJ.jm")
        free("KZ", aliases = mapOf("balapaninternational.kz" to "BalapanInternational.kz", "jibekjoly.kz" to "JibekJoly.kz"))
        free("LB", aliases = mapOf("sensestv.lb" to "SensesTV.lb"))
        free("MA", aliases = mapOf("2mmonde.ma" to "2MMonde.ma", "chadatv.ma" to "ChadaTV.ma"))
        free("MC", aliases = mapOf("tvmonaco.mc" to "TVMonaco.mc"))
        free("MD", aliases = mapOf("realitateatv.md" to "RealitateaTV.md"))
        free("NG", aliases = mapOf("channels24.ng" to "Channels24.ng"))
        free("PK", aliases = mapOf("92news.pk" to "92NewsHD.pk", "arynews.pk" to "ARYNews.pk",
            "dunyanews.pk" to "DunyaNews.pk", "newsone.pk" to "NewsOne.pk"))
        free("PL", "PolsatX.pl", aliases = mapOf("wPolsce.pl.pl" to "WPolscePL.pl"))
        free("PT", "SICNoticias.pt", "TVIFiccao.pt")
        free("QA", aliases = mapOf("baraem.qa" to "Baraem.qa", "beindrama1.qa" to "beINDrama1.qa",
            "beinmovies1premiere.qa" to "beINMovies1Premiere.qa", "beinmovies2action.qa" to "beINMovies2Action.qa",
            "beinmovies3drama.qa" to "beINMovies3Drama.qa", "beinmovies4family.qa" to "beINMovies4Family.qa"))
        free("TH", aliases = mapOf("TRUE4U.th" to "True4U.th"))
        free("TR", aliases = mapOf("TURKHABERTV.tr" to "TurkHaberTV.tr"))
        free("TT", "SankhyaTV.tt")
        free("UA", aliases = mapOf(
            "8канал.ua" to "Channel8.ua", "11kanaldnepr.ua" to "Channel11.ua", "ekotv.ua" to "EkoTV.ua",
            "megogoспорт.ua" to "MEGOGOSport.ua", "oneplanet.ua" to "OnePlanet.ua",
            "tv4ternopil.ua" to "TV4.ua", "тва.ua" to "TVA.ua", "піксель.ua" to "PixelTV.ua",
            "конкурентукраїна.ua" to "KonkurentUkraine.ua", "сонце.ua" to "Sonce.ua",
            "viasatkino.ua" to "ViasatKino.ua", "viasatkinoworld.ua" to "ViasatKinoWorld.ua",
            "viasatkinoaction.ua" to "ViasatKinoAction.ua", "viasatkinocomedy.ua" to "ViasatKinoComedy.ua",
            "суспільнеодеса.ua" to "SuspilneOdesa.ua", "суспільнеполтава.ua" to "SuspilnePoltava.ua",
            "суспільнеспорт.ua" to "SuspilneSport.ua", "суспільнеужгород.ua" to "SuspilneUzhhorod.ua",
            "суспільнечеркаси.ua" to "SuspilneCherkasy.ua"
        ))
    }.associateBy { it.url }

    fun feed(url: String) = byUrl[url]
    fun sources(country: String) = byUrl.values.filter { it.serves(country) }.map { it.url }
    fun requiresTitle(url: String) = url == TUBI || url == XUMO
    fun encoding(url: String) = if (url.startsWith(FREE)) "gzip" else "identity"
}

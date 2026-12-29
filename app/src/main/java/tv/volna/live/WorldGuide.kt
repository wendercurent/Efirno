package tv.volna.live

/** Only enable country files with matching catalogue IDs. Never interpolate arbitrary input. */
internal object WorldGuide {
    private const val NEXUS = "https://dearbulut.github.io/iptv/epg/"
    private const val KANYA = "https://epg.kanya.io/us/guide.xml.gz"
    private const val ATLAS = "https://broadcastatlas.com/guide.xml.gz"
    private const val DOUBO = "https://doubo.tv/epg/doubo.xml.gz"
    private const val TELEONLINE = "https://teleonline.github.io/epg/epg.xml.gz"
    private val nexus = "AE AF AR AT AU BG BO BR CA CH CL CM CN CO CR CU CY CZ DE DK DO DZ ES FR GE GT HK HN HU ID IE IL IN IR IT JP KR LU MA MD MK MN MX MZ NL PE PK PL PR PT PY QA RO RS RU SG SK SM SV TH TR UA UK US UY VE VN ZA".split(' ').toSet()
    private val atlas = "AL AT AU BR CA CH CN CO CZ DE DO EE EG ES FI FR HK ID IE IL IN IQ IT JP LB LT LU MN MX MY NL NZ PL PR PT QA RO RU SA SE SG SV TH TR TW UA UK US VE ZA".split(' ').toSet()
    private val doubo = "AE AT AU BA BE BH BR CA CL CN CO CY CZ DE DK DO EE ES FI FR GR HK HU ID IE IL IN IQ IT JP KR LU MN MT MX MY NL NZ PH PL PT RO RS RU SA SG SK TR UK US VN ZA".split(' ').toSet()
    private val resolutions = setOf("SD", "HD", "FHD", "UHD", "4K")
    private val spanishIds = mapOf(
        "24 horas Canarias" to "24HorasCanarias.es",
        "Atrescine" to "Atrescine.es",
        "Bon Dia TV" to "BonDiaTV.es",
        "Canal Hollywood HD" to "CanalHollywood.es",
        "Canal Taronja Anoia" to "CanalTaronjaAnoia.es",
        "Canal Terrassa" to "CanalTerrassa.es",
        "EmpordaTV" to "EmpordaTV.es",
        "Historia" to "Historia.es",
        "Popular TV Cantabria" to "PopularTVCantabria.es",
        "TV Costa Brava" to "TVCostaBrava.es"
    )

    private const val SHARE = "https://epgshare01.online/epgshare01/epg_ripper_"
    private val alternate = mapOf("IN" to listOf("IN4"),
        "TR" to listOf("TR3"), "RO" to listOf("RO2"))
    // Keep local station numbers, language markers and city prefixes bound to their provider.
    private val regional = mapOf(
        "GR1" to mapOf("Βεργίνα.TV.gr" to "VerginaTV.gr"),
        "IL1" to mapOf("כאן.11.il" to "Kan11.il", "כאן.חינוכית.il" to "KanEducational.il",
            "ערוץ.הריאליטי.il" to "RealityChannel.il"),
        "JP2" to mapOf("テレ東.jp" to "TVTokyo.jp@JOTXDTV"),
        "US2" to mapOf(
            "News.12.Long.Island.us2" to "News12LongIsland.us",
            "News.12.Hudson.Valley.us2" to "News12HudsonValley.us",
            "News.12.Connecticut.us2" to "News12Conneticut.us",
            "News.12.New.Jersey.us2" to "News12NewJersey.us"),
        "VN1" to mapOf("HTV.Thể.thao.vn" to "HTVSports.vn", "ON.Vie.Giải.trí.vn" to "ONVieGiaiTri.vn"),
        "UA1" to mapOf(
            "#НАШЕ.music.HD.[UA-UA].ua" to "NASHEMusic.ua",
            "1+1.International.[UA-UA].ua" to "1Plus1International.ua",
            "1+1.Марафон.[UA-UA].ua" to "1Plus1Marafon.ua",
            "36,6.TV.[UA-UA].ua" to "366TV.ua",
            "5.канал.[UA-UA].ua" to "Channel5.ua",
            "ATR.[UA-UA].ua" to "ATR.ua",
            "FILMUA.Live.[UA-UA].ua" to "FilmUALive.ua",
            "FILMUADrama.[UA-UA].ua" to "FilmUADrama.ua",
            "Happy.Radio.TV.[UA-UA].ua" to "HappyRadioTV.ua",
            "Lale.[UA-UA].ua" to "Lale.ua",
            "Lux.TV.[UA-UA].ua" to "LuxTV.ua",
            "Megogo.Music.[UA-UA].ua" to "MegogoMusic.ua",
            "ProKino.[UA-UA].ua" to "Prokino.ua",
            "Super+.[UA-UA].ua" to "SuperPlus.ua",
            "UPL.TV.[UA-UA].ua" to "UPLTV.ua",
            "UTravel.[UA-UA].ua" to "UTravel.ua",
            "Інтер+.[UA-UA].ua" to "InterPlus.ua",
            "Аверс.[UA-UA].ua" to "Avers.ua",
            "Армія.ТБ.[UA-UA].ua" to "ArmyTV.ua",
            "Дача.[UA-UA].ua" to "Dacha.ua",
            "ДніпроTV.[UA-UA].ua" to "DniproTV.ua",
            "Дім.[UA-UA].ua" to "DIM.ua",
            "Еспресо.TV.[UA-UA].ua" to "EspresoTV.ua",
            "Київ.24.[UA-UA].ua" to "Kyiv.ua",
            "Кус-Кус.[UA-UA].ua" to "KusKus.ua",
            "Мега.[UA-UA].ua" to "Mega.ua",
            "Ми-Україна+.[UA-UA].ua" to "MyUkrainaPlus.ua",
            "Музвар.[UA-UA].ua" to "Muzvar.ua",
            "НТН.[UA-UA].ua" to "NTN.ua",
            "Надія.[UA-UA].ua" to "HopeChannelUkraine.ua",
            "Перший.[UA-UA].ua" to "Pershyi.ua",
            "ПлюсПлюс.[UA-UA].ua" to "PLUSPLUS.ua",
            "ПравдаТУТ.Львів.[UA-UA].ua" to "PravdaTUTLviv.ua",
            "Репортер.[UA-RU].ua" to "Reporter.ua",
            "Рибалка.[UA-UA].ua" to "Rybalka.ua",
            "Рівне.1.[UA-UA].ua" to "Rivne1.ua",
            "СК1.[UA-UA].ua" to "SK1.ua",
            "Сварожичи.[UA-UA].ua" to "Svarozhychy.ua",
            "Суспільне.Івано-Франківськ.[UA-UA].ua" to "SuspilneIvanoFrankivsk.ua",
            "Суспільне.Вінниця.[UA-UA].ua" to "SuspilneVinnytsia.ua",
            "Суспільне.Дніпро.[UA-UA].ua" to "SuspilneDnipro.ua",
            "Суспільне.Донбас.[UA-UA].ua" to "SuspilneDonbas.ua",
            "Суспільне.Житомир.[UA-UA].ua" to "SuspilneZhytomyr.ua",
            "Суспільне.Запоріжжя.[UA-UA].ua" to "SuspilneZaporizhzhya.ua",
            "Суспільне.Київ.[UA-UA].ua" to "SuspilneKyiv.ua",
            "Суспільне.Крим.[UA-UA].ua" to "SuspilneKrym.ua",
            "Суспільне.Кропивницький.[UA-UA].ua" to "SuspilneKropyvnytskyi.ua",
            "Суспільне.Культура.[UA-UA].ua" to "SuspilneKultura.ua",
            "Суспільне.Луцьк.[UA-UA].ua" to "SuspilneLutsk.ua",
            "Суспільне.Львів.[UA-UA].ua" to "SuspilneLviv.ua",
            "Суспільне.Миколаїв.[UA-UA].ua" to "SuspilneMykolaiv.ua",
            "Суспільне.Одеса.[UA-UA].ua" to "SuspilneOdesa.ua",
            "Суспільне.Полтава.[UA-UA].ua" to "SuspilnePoltava.ua",
            "Суспільне.Рівне.[UA-UA].ua" to "SuspilneRivne.ua",
            "Суспільне.Спорт.[UA-UA].ua" to "SuspilneSport.ua",
            "Суспільне.Суми.[UA-UA].ua" to "SuspilneSumy.ua",
            "Суспільне.Тернопіль.[UA-UA].ua" to "SuspilneTernopil.ua",
            "Суспільне.Ужгород.[UA-UA].ua" to "SuspilneUzhhorod.ua",
            "Суспільне.Харків.[UA-UA].ua" to "SuspilneKharkiv.ua",
            "Суспільне.Хмельницький.[UA-UA].ua" to "SuspilneKhmelnytskyi.ua",
            "Суспільне.Черкаси.[UA-UA].ua" to "SuspilneCherkasy.ua",
            "Суспільне.Чернівці.[UA-UA].ua" to "SuspilneChernivtsi.ua",
            "Суспільне.Чернігів.[UA-UA].ua" to "SuspilneChernihiv.ua",
            "ТЮСО.[UA-UA].ua" to "TUSO.ua",
            "Телевсесвіт.[UA-UA].ua" to "Televsesvit.ua",
            "Тернопіль.1.[UA-UA].ua" to "Ternopil1.ua"
        ),
        "KE1" to mapOf(
            "[266].KASS.TV.ke" to "KassTV.ke",
            "[269].Inooro.TV.ke" to "InooroTV.ke",
            "[275].K24.ke" to "K24.ke",
            "[276].Kameme.TV.ke" to "KamemeTV.ke",
            "[311].Akili.Kids.ke" to "AkiliKids.ke"
        ),
        "BR1" to mapOf(
            "São.Paulo/SP..AXN.br" to "AXN.br",
            "São.Paulo/SP..Agro.Mais.br" to "AgroMais.br",
            "São.Paulo/SP..Animal.Planet.br" to "AnimalPlanet.br",
            "São.Paulo/SP..Arte.1.br" to "Arte1.br",
            "São.Paulo/SP..Band.News.br" to "BandNews.br",
            "São.Paulo/SP..Band.Sports.br" to "BandSports.br",
            "São.Paulo/SP..CNN.Brasil.br" to "CNNBrasil.br",
            "São.Paulo/SP..Canal.Rural.br" to "CanalRural.br",
            "São.Paulo/SP..Canal.do.Boi.br" to "CanaldoBoi.br",
            "São.Paulo/SP..Cinemax.br" to "Cinemax.br",
            "São.Paulo/SP..Combate.br" to "Combate.br",
            "São.Paulo/SP..Cultura.br" to "TVCultura.br",
            "São.Paulo/SP..Discovery.Theater.HD.³.br" to "DiscoveryTheater.br",
            "São.Paulo/SP..ESPN.3.HD.br" to "ESPN3.br",
            "São.Paulo/SP..Espn.4.br" to "ESPN4.br",
            "São.Paulo/SP..FISH.TV.br" to "FishTV.br",
            "São.Paulo/SP..Fashion.TV.HD.br" to "FashionTV.br",
            "São.Paulo/SP..GNT.br" to "GNT.br",
            "São.Paulo/SP..GloboNews.br" to "GloboNews.br",
            "São.Paulo/SP..Gloob.br" to "Gloob.br",
            "São.Paulo/SP..HBO.2.br" to "HBO2.br",
            "São.Paulo/SP..HBO.Family.br" to "HBOFamily.br",
            "São.Paulo/SP..HBO.HD.³.br" to "HBO.br",
            "São.Paulo/SP..HBO.MUNDI.HD.br" to "HBOMundi.br",
            "São.Paulo/SP..HBO.Signature.br" to "HBOSignature.br",
            "São.Paulo/SP..Hbo.Pop.br" to "HBOPop.br",
            "São.Paulo/SP..History.Hd.br" to "History.br",
            "São.Paulo/SP..Play.TV.br" to "PlayTV.br",
            "São.Paulo/SP..RIT.TV.br" to "RITTV.br",
            "São.Paulo/SP..Record.News..br" to "RecordNews.br",
            "São.Paulo/SP..Rede.Gospel.br" to "RedeGospel.br",
            "São.Paulo/SP..Rede.Vida.br" to "RedeVida.br",
            "São.Paulo/SP..SporTV.2.br" to "SporTV2.br",
            "São.Paulo/SP..SporTV.3..br" to "SporTV3.br",
            "São.Paulo/SP..TV.Escola.br" to "TVEscola.br",
            "São.Paulo/SP..TV.Justiça.br" to "TVJustica.br",
            "São.Paulo/SP..TV.Pai.Eterno.br" to "TVPaiEterno.br",
            "São.Paulo/SP..TV.Rá.Tim.Bum.br" to "TVRaTimBum.br",
            "São.Paulo/SP..TV.Senado.br" to "TVSenado.br",
            "São.Paulo/SP..Telecine.Action.br" to "TelecineAction.br",
            "São.Paulo/SP..Telecine.Cult.br" to "TelecineCult.br",
            "São.Paulo/SP..Telecine.Fun.br" to "TelecineFun.br",
            "São.Paulo/SP..Telecine.Premium.br" to "TelecinePremium.br",
            "São.Paulo/SP..Telecine.Touch.br" to "TelecineTouch.br",
            "São.Paulo/SP..Terra.Viva.br" to "TerraViva.br",
            "São.Paulo/SP..Woohoo.br" to "WooHoo.br"
        )
    )

    fun sources(country: String) = buildList {
        for (file in alternate[country].orEmpty()) add("$SHARE$file.xml.gz")
        if (country == "RU") add("https://programtv.ru/xmltv.xml.gz")
        if (country == "US") add(KANYA)
        if (country == "ES") add(TELEONLINE)
        if (country in nexus) add(NEXUS + country.lowercase() + ".xml.gz")
        if (country in atlas) add(ATLAS)
        if (country in doubo) add(DOUBO)
    }

    fun shared(url: String) = url == ATLAS || url == DOUBO || url == StationGuide.TV_EPG
    fun strict(url: String) = shared(url) || url.startsWith(NEXUS) || url == KANYA || url == TELEONLINE ||
        PlatformGuide.feed(url) != null || StationGuide.feed(url) != null

    // National feeds may differ in resolution. Time zones, languages and regions stay distinct.
    fun channelId(url: String, id: String): String? {
        if (url.startsWith(SHARE)) regional[url.removePrefix(SHARE).removeSuffix(".xml.gz")]?.get(id)?.let { return it }
        if (url == TELEONLINE) return spanishIds[id]
        if (url == KANYA && id.length == 24 && id.all { it in "0123456789abcdef" }) return "Pluto-$id.us"
        return if (id.substringAfter('@', "") in resolutions) id.substringBefore('@') else id
    }
}

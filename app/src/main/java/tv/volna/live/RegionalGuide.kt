package tv.volna.live

/** A local studio and a national timeshift have different schedules, even in the same time zone. */
internal object RegionalGuide {
    const val EPGX = "https://epgx.net/epg.xml.gz"
    private const val OPEN = "https://www.open-epg.com/files/russia.xml.gz"
    private const val PROGRAM = "https://programtv.ru/xmltv.xml.gz"

    private val bySource = buildMap {
        val epgx = mutableMapOf<String, String>()
        val open = mutableMapOf<String, String>()
        val program = mutableMapOf<String, String>()
        fun station(target: String, x: String, o: String = "", p: String = "") {
            epgx[x] = target
            if (o.isNotEmpty()) open[o] = target
            if (p.isNotEmpty()) program[p] = target
        }
        station("Fast-36634f9396b08b83.ru", "8kanal-krasnoyarsk")
        station("Fast-246e741a1e60fd57.ru", "tmtv", "TMTV.ru")
        station("Fast-2bb91ffffe1b0274.ru", "ugra-travel")
        station("Fast-4d5026467dc2daae.ru", "aktis")
        station("Fast-f909a47baf34cb20.ru", "arig-us-24", "Arigus.ru", "859")
        station("Fast-e481fb9ed272f2d4.ru", "bars", "Bars.ru")
        station("Fast-4c18e2dd2059fe7d.ru", "brianskaya-gubernia", "BrianskajaGubernia.ru", "688")
        station("Fast-88adf0838a3f29b4.ru", "buriaad", "Burjaad.ru")
        station("Fast-d39c12789d04845d.ru", "volgograd-1", "Volgograd1.ru", "1447")
        station("Fast-878ffd5b30771000.ru", "vremia-n")
        station("Fast-675a1c3990517f8a.ru", "gubernia-33", "Gubernia33.ru")
        station("Fast-b0d650cf53e81dd4.ru", "dzenzhinsk-tv", "DzerzhinskTV.ru")
        station("Fast-691bbb06269e34c0.ru", "ivanovo-ot", "IvanovoObschestvennoeTV.ru")
        station("Fast-500c1b58ca355be1.ru", "kabardino-balkaria")
        station("Fast-f5125ee04aea6e52.ru", "kuzbas1", "Kuzbass1.ru")
        station("Fast-0acbc68de613fb81.ru", "mamonttv", "MamontTV.ru")
        station("Fast-cd55ffc5cfad725d.ru", "udmurtia", "Udmurtija.ru", "1705")
        station("Fast-300db53935984d34.ru", "49kanal", "49KanalNovosibirsk.ru", "835")
        station("Fast-402bfd77054ead2d.ru", "nts-irbit", "NTSIrbit.ru")
        station("Fast-cb9798728626e5c1.ru", "nash-dom", p = "1752")
        station("Fast-4708b46bbdcfbee0.ru", "oblast45")
        station("Fast-2f83f2befb4e853a.ru", "omsk-tv", "OmskTV.ru")
        station("Fast-16581873208dbc1b.ru", "pervy-tulsky", p = "1047")
        station("Fast-e5ac612d8ca3ebc8.ru", "pro-zhizn", "ProZhizn.ru")
        station("Fast-c9c997b2e9efefd4.ru", "zabajkajkalje")
        station("Fast-50950cfde07c96fa.ru", "rybinsk40", "Rybinsk40.ru", "1846")
        station("Fast-aa23873d2857faad.ru", "sampo-tv", "SampoTV.ru")
        station("Fast-190573e5b54e36a5.ru", "saratov-24", "Saratov24.ru", "1437")
        station("Fast-ba5f464dcb23283a.ru", "tv-guberniya", "TVGubernia.ru")
        station("Fast-9d1affd049d5c38c.ru", "trk-yugansk", "TRKJugansk.ru")
        station("Fast-ba00b7c25214cee2.ru", "tagil-tv-24", "TagilTV24.ru")
        station("Fast-89fce6e96df7ea56.ru", "takt", "Takt24.ru")
        station("Fast-f4407e00f2953b2a.ru", "tverskoy-prospekt", "TverskojProspekt.ru")
        station("Fast-41c695669a09a74f.ru", "teotv", p = "2319")
        station("Fast-9e98616118ef74f8.ru", "tivikom")
        station("Fast-732a3124975b7157.ru", "tomskoe-vremia", "TomskoeVremia.ru")
        station("Fast-2e4ffb58267cf347.ru", "tuva24", "Tuva24.ru")
        station("Fast-696846dfcbeafe53.ru", "tumenskoe-vremia", "TumenskoeVremia.ru")
        station("Fast-50e57cf482438c9c.ru", "efir24-relax", "Efir.ru")
        station("Fast-9b2c7432d439b546.ru", "yamal-region", "JamalRegion.ru")
        station("RTRPlaneta.ru@Asia", "rtr-planeta-azia", "RTRPlanetaAsia.ru")
        epgx["utrk-muzyka-kg"] = "Music.kg"
        put(EPGX, epgx)
        put(OPEN, open)
        put(PROGRAM, program)
        fun market(file: String, vararg ids: Pair<String, String>) {
            put("https://www.open-epg.com/files/$file.xml.gz", mapOf(*ids))
        }
        market("bosnia", "FederalnaTV.ba" to "Federalnatelevizija.ba")
        market("canada", "TV5.ca" to "TV5QuebecCanada.ca")
        market("china",
            "CHC2.cn" to "CHCHomeTheater.cn", "GuiZhouWeiShi.cn" to "GuizhouTV.cn",
            "HeiLongJiangWeiShi.cn" to "HeilongjiangTV.cn", "JiangXiWeiShi.cn" to "JiangxiTV.cn",
            "LiaoNingWeiShi.cn" to "LiaoningTV.cn", "TianJinWeiShi.cn" to "TianjinTV.cn",
            "LiYuan.cn" to "LiyuanTV.cn")
        market("egypt", "RotanaCinemaMasrEn.eg" to "RotanaCinemaEgypt.eg")
        market("france", "BFMToulonVar.fr" to "BFMVar.fr", "DiscoveryInvestigation.fr" to "InvestigationDiscovery.fr",
            "LeFigaroTV.fr" to "LeFigaroTVIledeFrance.fr")
        market("germany",
            "AllgaeuTV.de" to "AllgauTV.de", "HopeTV.de" to "HopeChannelGerman.de",
            "OKWeinstrasse.de" to "OKWeinstrasseNeustadt.de", "QVC2.de" to "QVCZwei.de", "TVAOstbayern.de" to "TVA.de")
        market("greece", "CORFUTV.gr" to "CorfuChannel.gr", "MEGA.gr" to "MegaChannel.gr",
            "OPENBEYOND.gr" to "OpenTV.gr", "StarKentrikSEllDas.gr" to "StarKentrikisElladas.gr")
        market("hungary", "Spiler1TV.hu" to "Spiler1.hu", "Spiler2TV.hu" to "Spiler2.hu")
        market("india", "IndiaNewsPunjab.in" to "IndiaNewsPunjabHimachal.in", "NKTVPLUS.in" to "NKTV24x7.in")
        market("israel",
            "childhood.il" to "Yalduti.il", "childhoodsongs.il" to "YaldutiSongs.il",
            "kids.il" to "ArutzHaYeladim.il", "kiryoki.il" to "KaraokeChannel.il", "wonder.il" to "Pele.il")
        market("jamaica", "MTMTV.jm" to "MercyandTruthMinistriesTelevision.jm")
        market("japan", "7TereDong.jp" to "TVTokyo.jp@JOTXDTV", "LiVE.jp" to "Weathernews.jp")
        market("macedonia", "AlsatM.mk" to "Alsat.mk")
        market("malta", "ParliamentChannel.mt" to "ParliamentofMalta.mt")
        market("mongolia", "MN25.mn" to "TV25.mn")
        market("netherlands", "RTVWest.nl" to "OmroepWest.nl")
        market("norway", "TVOestfold.no" to "TVOstfold.no")
        market("poland", "TVRelax.pl" to "TelewizjaRelax.pl")
        market("serbia", "NovaS.rs" to "Nova.rs", "PannonRTV.rs" to "PannonTV.rs")
        market("taiwan",
            "456536Tw.tw" to "CTiVariety.tw", "456507Tw.tw" to "DaAi1.tw", "456633Tw.tw" to "DaAi2.tw",
            "DiscoveryAsia.tw" to "DiscoveryAsiaTaiwan.tw", "456552Tw.tw" to "EBCNews.tw",
            "456558Tw.tw" to "EBCFinancialNews.tw", "Tw17.tw" to "FTV.tw", "456642Tw.tw" to "FTVOne.tw",
            "Tw4.tw" to "FTVTaiwan.tw", "456517Tw.tw" to "HakkaTV.tw", "543802Tw.tw" to "IndigenousTV.tw",
            "456505Tw.tw" to "TTV.tw", "TVBS3.tw" to "TVBSNews.tw", "TaiwanPlus.tw" to "TaiwanPlusTV.tw",
            "456509Tw.tw" to "BeautifulLifeTV.tw", "456514Tw.tw" to "GoodTV.tw", "25.tw" to "Good2.tw")
        market("thailand", "CH8.th" to "Channel8.th")
        market("turkey", "GZTTV.tr" to "GZT.tr", "HTSpor.tr" to "HTSporTV.tr")
        market("venezuela", "TLT.ve" to "LaTeleTuya.ve")
        market("vietnam",
            "ANTV.vn" to "AnNinhTV.vn", "HTVCGiaDinh.vn" to "HTVCFamily.vn", "HTVCPhim.vn" to "HTVCMovies.vn",
            "ONPhimViT.vn" to "ONPhimViet.vn", "VTV5TayNamB.vn" to "VTV5TayNamBo.vn")
    }

    fun stations(url: String): Map<String, String>? = bySource[url]
}

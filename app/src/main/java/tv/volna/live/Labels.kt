package tv.volna.live

import java.util.Locale
import java.util.TimeZone

object Labels {
    private val language = Locale.forLanguageTag("ru")
    private val countries = java.util.concurrent.ConcurrentHashMap<String,String>()
    private val englishCountries = java.util.concurrent.ConcurrentHashMap<String,String>()
    private fun countryName(code: String, english: Boolean): String {
        if (code.length != 2 || code.any { it !in 'A'..'Z' }) return code
        val names = if (english) englishCountries else countries
        return names.getOrPut(code) {
            Locale.Builder().setRegion(code).build().getDisplayCountry(if (english) Locale.ENGLISH else language)
                .ifEmpty { code }
        }
    }
    fun country(code: String): String = if (!Lang.english) russianCountry(code)
        else countryName(if(code=="UK") "GB" else code,true)

    fun russianCountry(code: String): String = if (code == "UK") "Великобритания" else countryName(code,false)

    fun compactCountry(code: String): String = when (code) {
        "US" -> tr("США","USA")
        "UK","GB" -> tr("Великобритания","UK")
        else -> country(code)
    }

    fun channelCount(size: Int, english: Boolean = Lang.english): String {
        if (english) return if (size == 1) "1 channel" else "$size channels"
        val suffix = when {
            size % 100 in 11..14 -> "ов"
            size % 10 == 1 -> ""
            size % 10 in 2..4 -> "а"
            else -> "ов"
        }
        return "$size канал$suffix"
    }

    fun sourceCount(size: Int, english: Boolean = Lang.english): String {
        if (english) return if (size == 1) "1 source" else "$size sources"
        val noun = when {
            size % 100 in 11..14 -> "источников"
            size % 10 == 1 -> "источник"
            size % 10 in 2..4 -> "источника"
            else -> "источников"
        }
        return "$size $noun"
    }

    val categories = mapOf(
        "auto" to "Авто", "animation" to "Анимация", "business" to "Бизнес",
        "classic" to "Классика", "comedy" to "Юмор", "cooking" to "Кулинария",
        "culture" to "Культура", "documentary" to "Документальные",
        "education" to "Образование", "entertainment" to "Развлечения",
        "family" to "Семейные", "general" to "Общие", "interactive" to "Интерактивные",
        "kids" to "Детские", "legislative" to "Парламентские", "lifestyle" to "Образ жизни",
        "movies" to "Кино", "music" to "Музыка", "news" to "Новости",
        "outdoor" to "Природа", "public" to "Общественные", "relax" to "Отдых",
        "religious" to "Религия", "series" to "Сериалы", "science" to "Наука",
        "shop" to "Телемагазины", "sports" to "Спорт", "travel" to "Путешествия",
        "weather" to "Погода", "woman" to "Женские", "xxx" to "18+", "other" to "Разное"
    )
    private val englishCategories = mapOf("auto" to "Cars", "classic" to "Classics",
        "kids" to "Kids", "xxx" to "18+", "woman" to "Women", "relax" to "Relaxation")
    fun category(id: String) = if (Lang.english) englishCategories[id] ?: id.replaceFirstChar { it.uppercase() }
        else categories[id] ?: id

    private val areas = mapOf(
        "Адыгея" to "Adygea",
        "Республика Алтай" to "Altai Republic",
        "Алтайский край" to "Altai Krai",
        "Амурская область" to "Amur Region",
        "Архангельская область" to "Arkhangelsk Region",
        "Астраханская область" to "Astrakhan Region",
        "Башкортостан" to "Bashkortostan",
        "Белгородская область" to "Belgorod Region",
        "Брянская область" to "Bryansk Region",
        "Бурятия" to "Buryatia",
        "Чечня" to "Chechnya",
        "Челябинская область" to "Chelyabinsk Region",
        "Чукотка" to "Chukotka",
        "Чувашия" to "Chuvashia",
        "Дагестан" to "Dagestan",
        "Ингушетия" to "Ingushetia",
        "Иркутская область" to "Irkutsk Region",
        "Ивановская область" to "Ivanovo Region",
        "Камчатский край" to "Kamchatka",
        "Кабардино-Балкария" to "Kabardino-Balkaria",
        "Карачаево-Черкесия" to "Karachay-Cherkessia",
        "Краснодарский край" to "Krasnodar Krai",
        "Кемеровская область" to "Kemerovo Region",
        "Калининградская область" to "Kaliningrad Region",
        "Курганская область" to "Kurgan Region",
        "Хабаровский край" to "Khabarovsk Krai",
        "Ханты-Мансийский АО" to "Khanty-Mansi",
        "Кировская область" to "Kirov Region",
        "Хакасия" to "Khakassia",
        "Калмыкия" to "Kalmykia",
        "Калужская область" to "Kaluga Region",
        "Коми" to "Komi",
        "Костромская область" to "Kostroma Region",
        "Карелия" to "Karelia",
        "Курская область" to "Kursk Region",
        "Красноярский край" to "Krasnoyarsk Krai",
        "Ленинградская область" to "Leningrad Region",
        "Липецкая область" to "Lipetsk Region",
        "Магаданская область" to "Magadan Region",
        "Марий Эл" to "Mari El",
        "Мордовия" to "Mordovia",
        "Московская область" to "Moscow Region",
        "Москва" to "Moscow",
        "Мурманская область" to "Murmansk Region",
        "Ненецкий АО" to "Nenets",
        "Новгородская область" to "Novgorod Region",
        "Нижегородская область" to "Nizhny Novgorod Region",
        "Новосибирская область" to "Novosibirsk Region",
        "Омская область" to "Omsk Region",
        "Оренбургская область" to "Orenburg Region",
        "Орловская область" to "Oryol Region",
        "Пермский край" to "Perm Krai",
        "Пензенская область" to "Penza Region",
        "Приморский край" to "Primorsky Krai",
        "Псковская область" to "Pskov Region",
        "Ростовская область" to "Rostov Region",
        "Рязанская область" to "Ryazan Region",
        "Якутия" to "Yakutia",
        "Сахалинская область" to "Sakhalin Region",
        "Самарская область" to "Samara Region",
        "Саратовская область" to "Saratov Region",
        "Северная Осетия" to "North Ossetia",
        "Смоленская область" to "Smolensk Region",
        "Санкт-Петербург" to "St Petersburg",
        "Ставропольский край" to "Stavropol Krai",
        "Свердловская область" to "Sverdlovsk Region",
        "Татарстан" to "Tatarstan",
        "Тамбовская область" to "Tambov Region",
        "Томская область" to "Tomsk Region",
        "Тульская область" to "Tula Region",
        "Тверская область" to "Tver Region",
        "Тыва" to "Tuva",
        "Тюменская область" to "Tyumen Region",
        "Удмуртия" to "Udmurtia",
        "Ульяновская область" to "Ulyanovsk Region",
        "Волгоградская область" to "Volgograd Region",
        "Владимирская область" to "Vladimir Region",
        "Вологодская область" to "Vologda Region",
        "Воронежская область" to "Voronezh Region",
        "Ямало-Ненецкий АО" to "Yamalo-Nenets",
        "Ярославская область" to "Yaroslavl Region",
        "Еврейская АО" to "Jewish Autonomous Region",
        "Забайкальский край" to "Zabaykalsky Krai",
        "Калининград" to "Kaliningrad", "Самара" to "Samara", "Екатеринбург" to "Yekaterinburg",
        "Омск" to "Omsk", "Новосибирск" to "Novosibirsk", "Иркутск" to "Irkutsk", "Якутск" to "Yakutsk",
        "Владивосток" to "Vladivostok", "Магадан" to "Magadan", "Камчатка" to "Kamchatka"
    )
    fun area(value: String) = if (Lang.english) areas[value] ?: value else value

    private val russian = mapOf(
        "AD" to "Адыгея", "AL" to "Республика Алтай", "ALT" to "Алтайский край",
        "AMU" to "Амурская область", "ARK" to "Архангельская область", "AST" to "Астраханская область",
        "BA" to "Башкортостан", "BEL" to "Белгородская область", "BRY" to "Брянская область",
        "BU" to "Бурятия", "CE" to "Чечня", "CHE" to "Челябинская область",
        "CHU" to "Чукотка", "CU" to "Чувашия", "DA" to "Дагестан", "IN" to "Ингушетия",
        "IRK" to "Иркутская область", "IVA" to "Ивановская область", "KAM" to "Камчатский край",
        "KB" to "Кабардино-Балкария", "KC" to "Карачаево-Черкесия", "KDA" to "Краснодарский край",
        "KEM" to "Кемеровская область", "KGD" to "Калининградская область", "KGN" to "Курганская область",
        "KHA" to "Хабаровский край", "KHM" to "Ханты-Мансийский АО", "KIR" to "Кировская область",
        "KK" to "Хакасия", "KL" to "Калмыкия", "KLU" to "Калужская область", "KO" to "Коми",
        "KOS" to "Костромская область", "KR" to "Карелия", "KRS" to "Курская область",
        "KYA" to "Красноярский край", "LEN" to "Ленинградская область", "LIP" to "Липецкая область",
        "MAG" to "Магаданская область", "ME" to "Марий Эл", "MO" to "Мордовия",
        "MOS" to "Московская область", "MOW" to "Москва", "MUR" to "Мурманская область",
        "NEN" to "Ненецкий АО", "NGR" to "Новгородская область", "NIZ" to "Нижегородская область",
        "NVS" to "Новосибирская область", "OMS" to "Омская область", "ORE" to "Оренбургская область",
        "ORL" to "Орловская область", "PER" to "Пермский край", "PNZ" to "Пензенская область",
        "PRI" to "Приморский край", "PSK" to "Псковская область", "ROS" to "Ростовская область",
        "RYA" to "Рязанская область", "SA" to "Якутия", "SAK" to "Сахалинская область",
        "SAM" to "Самарская область", "SAR" to "Саратовская область", "SE" to "Северная Осетия",
        "SMO" to "Смоленская область", "SPE" to "Санкт-Петербург", "STA" to "Ставропольский край",
        "SVE" to "Свердловская область", "TA" to "Татарстан", "TAM" to "Тамбовская область",
        "TOM" to "Томская область", "TUL" to "Тульская область", "TVE" to "Тверская область",
        "TY" to "Тыва", "TYU" to "Тюменская область", "UD" to "Удмуртия", "ULY" to "Ульяновская область",
        "VGG" to "Волгоградская область", "VLA" to "Владимирская область", "VLG" to "Вологодская область",
        "VOR" to "Воронежская область", "YAN" to "Ямало-Ненецкий АО", "YAR" to "Ярославская область",
        "YEV" to "Еврейская АО", "ZAB" to "Забайкальский край"
    )
    fun region(code: String, fallback: String) =
        if (code.startsWith("RU-")) russian[code.drop(3)] ?: fallback else fallback

    private val offsets = mapOf(
        2 to "KGD", 4 to "AST SAM SAR UD ULY", 5 to "BA CHE KGN KHM ORE PER SVE TYU YAN",
        6 to "OMS", 7 to "AL ALT KEM KK KYA NVS TOM TY", 8 to "BU IRK",
        9 to "AMU ZAB", 10 to "KHA PRI YEV", 11 to "MAG SAK", 12 to "KAM CHU"
    ).flatMap { (offset, areas) -> areas.split(" ").map { "RU-" + it to offset } }.toMap()

    fun zones(country: String, version: String, areas: List<String>, zones: List<String>): List<String> {
        if (country == "RU") {
            val shift = version.removePrefix("Plus").toIntOrNull()
            if (version.startsWith("Plus") && shift != null && shift in 1..9) {
                return listOf("UTC+" + (3 + shift))
            }
            if (areas.isNotEmpty() && areas.all { it.startsWith("RU-") && it != "RU-SA" }) {
                return areas.map { "UTC+" + (offsets[it] ?: 3) }.distinct()
            }
        }
        return zones.map { id ->
            val seconds = TimeZone.getTimeZone(id).getOffset(System.currentTimeMillis()) / 1000
            val minutes = kotlin.math.abs(seconds) / 60
            "UTC" + (if (seconds < 0) "-" else "+") + (minutes / 60) +
                (if (minutes % 60 == 0) "" else ":" + minutes % 60)
        }.distinct()
    }

    fun zone(id: String, country: String): String {
        if (country != "RU") return id
        val shift = (id.removePrefix("UTC").toIntOrNull() ?: return id) - 3
        return when {
            shift > 0 -> tr("МСК+","MSK+") + shift
            shift < 0 -> tr("МСК","MSK") + shift
            else -> tr("МСК","MSK")
        }
    }
}

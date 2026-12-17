package tv.volna.live

import java.util.Locale
import java.util.TimeZone

object Labels {
    private val language = Locale.forLanguageTag("ru")
    private val countries = Locale.getISOCountries().associateWith {
        Locale.Builder().setRegion(it).build().getDisplayCountry(language)
    }

    fun country(code: String): String = if (code == "UK") "Великобритания" else countries[code] ?: code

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
    fun category(id: String) = categories[id] ?: id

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
            shift > 0 -> "МСК+" + shift
            shift < 0 -> "МСК" + shift
            else -> "МСК"
        }
    }
}

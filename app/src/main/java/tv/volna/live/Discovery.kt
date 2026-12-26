package tv.volna.live

import java.text.SimpleDateFormat
import java.util.*

object Geography {
    private val cities = mapOf(
        "Самарская область" to "Самара Тольятти", "Московская область" to "Подмосковье Москва",
        "Ленинградская область" to "Санкт-Петербург СПб", "Санкт-Петербург" to "Питер СПб",
        "Свердловская область" to "Екатеринбург", "Татарстан" to "Казань",
        "Башкортостан" to "Уфа Башкирия", "Нижегородская область" to "Нижний Новгород",
        "Ростовская область" to "Ростов-на-Дону", "Ханты-Мансийский АО" to "Сургут Югра",
        "Приморский край" to "Владивосток", "Краснодарский край" to "Сочи Краснодар",
        "Удмуртия" to "Ижевск", "Ямало-Ненецкий АО" to "Салехард",
        "Чувашия" to "Чебоксары", "Мордовия" to "Саранск", "Адыгея" to "Майкоп",
        "Якутия" to "Саха Якутск", "Калининградская область" to "Калининград",
        "Новосибирская область" to "Новосибирск", "Саратовская область" to "Саратов",
        "Ульяновская область" to "Ульяновск", "Дагестан" to "Махачкала",
        "Кемеровская область" to "Кемерово Кузбасс", "Пензенская область" to "Пенза",
        "Тульская область" to "Тула", "Вологодская область" to "Вологда Череповец"
    )
    private val roman = "a b v g d e zh z i y k l m n o p r s t u f kh ts ch sh shch _ y _ e yu ya".split(" ")
    fun latin(value: String) = buildString {
        for (c in searchTerms(value)) if (c in 'а'..'я') append(roman[c - 'а'].replace("_","")) else append(c)
    }
    fun key(label: String, extra: String = ""): String {
        val raw = searchTerms(label + " " + cities[label].orEmpty() + " " + extra)
        return raw + " " + latin(raw)
    }
    fun countryKey(code: String): String {
        val iso = if (code == "UK") "GB" else code
        val english = runCatching { Locale.Builder().setRegion(iso).build().getDisplayCountry(Locale.ENGLISH) }.getOrDefault("")
        return key(Labels.country(code) + " " + Labels.russianCountry(code), code + " " + iso + " " + english + when(code) {
            "RU" -> " РФ Россия Russia"
            "US" -> " США Америка USA"
            "UK", "GB" -> " Англия Британия"
            else -> ""
        })
    }

    private val examples = mapOf(2 to "Калининград", 3 to "Москва", 4 to "Самара", 5 to "Екатеринбург",
        6 to "Омск", 7 to "Новосибирск", 8 to "Иркутск", 9 to "Якутск", 10 to "Владивосток",
        11 to "Магадан", 12 to "Камчатка")
    fun timeLabel(zone: String, country: String, now: Long): String {
        val utc = zone.removePrefix("UTC")
        val city = if (country == "RU") examples[utc.toIntOrNull()] else null
        val local = SimpleDateFormat("HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("GMT" + utc) }
        return (city?.let(Labels::area) ?: zone) + "   " + local.format(Date(now)) +
            if (city != null) "  ·  " + Labels.zone(zone, country) else ""
    }
    fun scope(channels: List<Channel>, country: String, lockedSection: Boolean) =
        channels.filter { it.restricted == lockedSection && (country.isEmpty() || it.country == country) }

    fun region(channels: List<Channel>, f: Filters, region: String, national: Boolean): Filters {
        val zones = channels.asSequence().filter { it.country == f.country && region in it.regions }
            .flatMap { it.zones.asSequence() }.distinct().toList()
        return f.copy(region = region, zone = zones.singleOrNull().orEmpty(), national = national)
    }
}

internal data class CountryChoice(val code: String, val count: Int)

/** Prepared once on the catalogue worker. Country lists keep the original channel order. */
internal class ChannelIndex(val rows: List<Channel>) {
    val byId = rows.associateBy { it.id }
    private val byCountry = rows.groupBy { it.country }
    val countries = worldCountries(rows)
    val hasPersonal = rows.any { it.id.startsWith(PERSONAL) }
    fun forCountry(country: String) = if (country.isEmpty()) rows else byCountry[country].orEmpty()
}

internal fun Channel.inWorldCatalog() =
    !restricted && country.isNotBlank() && country != "ZZ" && !id.startsWith(PERSONAL)

internal fun worldCountries(channels: List<Channel>): List<CountryChoice> = channels.asSequence()
    .filter(Channel::inWorldCatalog)
    .groupingBy { it.country }.eachCount()
    .map { CountryChoice(it.key,it.value) }
    .sortedWith(compareByDescending<CountryChoice> { it.count }.thenBy { it.code })

internal fun List<CountryChoice>.highlights(current: String) = asSequence()
    .filterNot { it.code == current }.take(8).toList()

enum class Shelf(private val ru: String) {
    PICKS("Для вас"), DEVICE("Работает у меня"), RECENT("Недавно смотрели"), LIVE("Сейчас в эфире"), STARTED("Только началось"),
    SOON("Скоро в эфире"), HOUR("Закончится за час"), LOCAL("Рядом с вами"),
    MOVIES("Кино и сериалы"), POPULAR("В центре внимания");

    val title get() = tr(ru, when (this) {
        PICKS -> "For you"
        DEVICE -> "Works for me"
        RECENT -> "Recently watched"
        LIVE -> "Live now"
        STARTED -> "Just started"
        SOON -> "Starting soon"
        HOUR -> "Ends within an hour"
        LOCAL -> "Local channels"
        MOVIES -> "Films and series"
        POPULAR -> "Spotlight"
    })
}

// Keep the original listing in the guide, but avoid promoting outages on Home.
internal fun Schedule.featuredChannels(candidates: List<Channel>, now: Long): List<Channel> {
    val unique = candidates.distinctBy { it.id }
    return unique.filterNot { channel ->
        when (current(channel.id, now)?.title?.trim()?.lowercase(Locale.ROOT)) {
            "перерыв в вещании", "перерыв в трансляции", "профилактические работы",
            "окончание вещания", "off air", "off-air", "end of broadcast", "no transmission" -> true
            else -> false
        }
    }.ifEmpty { unique }.take(5)
}

fun Schedule.shelf(c: Channel, shelf: Shelf, now: Long): Show? {
    val live = current(c.id, now)
    return when (shelf) {
        Shelf.SOON -> next(c.id, now)?.takeIf { it.start - now <= 90 * 60000L }
        Shelf.STARTED -> live?.takeIf { now - it.start < 15 * 60000L }
        Shelf.HOUR -> live?.takeIf { it.end - now <= 60 * 60000L }
        else -> live
    }
}

fun orderedIds(ids: List<String>, id: String, position: Int): List<String> =
    ids.filterNot { it == id }.toMutableList().apply { add(position.coerceIn(0, size), id) }

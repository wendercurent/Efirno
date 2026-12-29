package tv.volna.live

import kotlin.random.Random

internal enum class ArrowAction(val ru: String, val en: String) {
    CONTROLS("Показать панель","Show controls"),
    NEXT("Следующий канал","Next channel"),
    PREVIOUS("Предыдущий канал","Previous channel"),
    PAUSE("Пауза или продолжить","Pause or resume"),
    GUIDE("Программа канала","Channel guide"),
    MINI("Мини-плеер","Mini player");

    val title get() = tr(ru,en)
    companion object {
        fun read(value: String?, fallback: ArrowAction) = values().firstOrNull { it.name == value } ?: fallback
    }
}

internal fun liveMime(url: String): String? {
    val clean = url.substringBefore('#').lowercase()
    val path = clean.substringBefore('?')
    val hints = clean.substringAfter('?', "").split('&')
    return when {
        path.startsWith("https://jmp2.uk/stvp-") ||
            path.endsWith(".m3u8") || path.endsWith(".m3u") || ".m3u8/" in path ||
            hints.any { it == "type=m3u8" || it == "format=m3u8" || it == "format=hls" || it == "type=hls" } ->
            "application/x-mpegURL"
        path.endsWith(".mpd") || ".mpd/" in path || "format=dash" in hints -> "application/dash+xml"
        else -> null
    }
}

internal fun preferredSource(c: Channel, tried: Set<Int>, last: String?, limit: Int,
                             experience: (Source) -> Int = { 0 }, signal: (Source) -> Signal): Int {
    fun host(src: Source) = src.url.substringAfter("://").substringBefore('/')
    val used = tried.mapTo(hashSetOf()) { host(c.sources[it]) }
    return c.sources.indices.filterNot { it in tried }.minWithOrNull(
        compareBy<Int> {
            val src = c.sources[it]
            val rank = experience(src)
            val state = signal(src)
            when {
                state == Signal.FAILED -> 90
                // Recent evidence on this network outranks a week-old remembered URL.
                state == Signal.VIDEO -> rank * 2 + if (src.url == last) 0 else 1
                rank >= 4 -> 70
                state == Signal.RESPONDS -> 10 + rank * 2 + if (src.url == last) 0 else 1
                else -> 30 + rank * 2 + if (src.url == last) 0 else 1
            }
        }.thenBy { host(c.sources[it]) in used }
            .thenBy { c.sources[it].geo }
            .thenBy { c.sources[it].intermittent }
            .thenBy { limit > 0 && c.sources[it].height > limit }
            .thenBy { !c.sources[it].url.startsWith("https://") }
            .thenBy { !c.sources[it].url.contains("/index.m3u8") }
    ) ?: 0
}

/** Draw countries first, so that a large catalogue cannot dominate a trip. */
internal class WorldTour(channels: List<Channel>, private val random: Random = Random.Default) {
    private val groups = channels.filterNot { it.restricted }.groupBy { it.country }
    private val countries = ArrayDeque<String>()
    private val recent = ArrayDeque<String>()
    private var lastCountry = ""

    fun draw(signal: (Channel) -> Signal): Channel? {
        if (groups.isEmpty()) return null
        repeat(groups.size) {
            if (countries.isEmpty()) {
                countries.addAll(groups.keys.shuffled(random))
                if (countries.size > 1 && countries.first() == lastCountry) countries.addLast(countries.removeFirst())
            }
            val key = countries.removeFirst()
            val options = groups.getValue(key).filter { signal(it) != Signal.FAILED }
            if (options.isEmpty()) return@repeat
            val fresh = options.filterNot { it.id in recent }
            val pool = fresh.ifEmpty { options }
            val good = pool.filter { signal(it) in listOf(Signal.VIDEO,Signal.RESPONDS) }
            val pick = good.ifEmpty { pool.filter { c -> c.sources.any { !it.geo && !it.intermittent } } }
                .ifEmpty { pool }.random(random)
            lastCountry = key
            recent.addLast(pick.id)
            if (recent.size > 32) recent.removeFirst()
            return pick
        }
        return null
    }
}

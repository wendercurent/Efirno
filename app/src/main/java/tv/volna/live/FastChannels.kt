package tv.volna.live

// Pinned public FAST and regional TV feeds. The registry comes from the APK, never
// from a personal playlist. An existing ID is a backup only, not permission to
// recreate a station that was removed from the primary directory.
internal object FastChannels {
    private val localId = Regex("""Fast-[0-9a-f]{16}\.[a-z]{2}""")
    private val market = Regex("[a-z]{2}")
    private val provider = Regex("[a-z0-9_]{2,32}")
    private val samsung = Regex("""https://jmp2\.uk/stvp-([A-Z]{2})[A-Z0-9]{6,24}""")
    private val pluto = Regex("""https://jmp2\.uk/plu-[a-f0-9]{24}\.m3u8""")
    private val roku = Regex("""https://jmp2\.uk/rok-[a-f0-9]{32}\.m3u8""")
    private val plex = Regex("""https://jmp2\.uk/plex-[a-f0-9]{24}-[a-f0-9]{24}\.m3u8""")
    private val region = Regex("RU-[A-Z]{2,3}")
    private val tubi = Regex("""https://live-manifest\.production-public\.tubi\.io/live/[a-f0-9-]{36}/playlist\.m3u8""")

    fun included(channels: List<Channel>) = channels.any { it.id.startsWith("Fast-") }

    private fun safe(url: String) = url.startsWith("https://") && '?' !in url && '#' !in url &&
        '%' !in url && ';' !in url && ".." !in url && Importer.usable(url) &&
        !Importer.transient.containsMatchIn(url) && !Importer.sensitiveStream("", url)

    private fun accepts(source: String, country: String, url: String): Boolean {
        if (!safe(url)) return false
        return when (source) {
            "samsungtvplus" -> samsung.matchEntire(url)?.groupValues?.get(1) ==
                (if (country == "UK") "GB" else country)
            "plutotv" -> pluto.matches(url)
            "roku" -> country == "US" && roku.matches(url)
            "plex" -> country in setOf("US","CA","UK","MX","AU","NZ","FR","ES") && plex.matches(url)
            "regional" -> country == "RU" &&
                url.substringAfter("://").substringBefore('/').endsWith(".cdn.ngenix.net") && url.endsWith(".m3u8")
            "tubi" -> country == "US" && tubi.matches(url)
            else -> provider.matches(source) && url.endsWith(".m3u8") && !url.startsWith("https://jmp2.uk/")
        }
    }

    fun merge(base: List<Channel>, lines: Sequence<String>, blocked: Set<String> = emptySet(),
              assigned: Set<String> = emptySet()): List<Channel> {
        val channels = base.associateByTo(linkedMapOf()) { it.id }
        val titles = hashSetOf<Pair<String, String>>()
        val used = hashSetOf<String>()
        for (channel in base) {
            titles.add(channel.country to channel.name.lowercase())
            channel.sources.forEach { used.add(it.url.substringBefore('?').substringBefore('#')) }
        }
        for (line in lines) {
            if (line.startsWith('#') || line.isBlank()) continue
            val fields = line.split('\t')
            if (fields.size != 7 && fields.size != 9) continue
            val (id, name, category, flag, provider) = fields
            val url = fields[5]
            val logo = fields[6]
            val baseId = id.substringBefore('@')
            val suffix = baseId.substringAfterLast('.')
            if (!market.matches(suffix) || baseId in blocked || id in blocked ||
                (id != baseId && provider != "regional") || url in assigned || url in used ||
                flag != "false" || name.isBlank() || name.length > 120 || category !in Labels.categories ||
                Importer.explicit("$id $name $category")) continue
            val country = suffix.uppercase()
            if (!accepts(provider, country, url)) continue
            val regional = provider == "regional"
            if (regional != (fields.size == 9)) continue
            val area = if (regional) fields[7] else "-"
            if (area != "-" && !region.matches(area)) continue
            val areas = if (area == "-") emptyList() else listOf(area)
            val height = if (regional) {
                fields[8].toIntOrNull()?.takeIf { it in 1..4320 } ?: continue
            } else 0
            val source = Source(url, height, geo = true)
            val current = channels[id]
            if (current != null) {
                if (current.restricted || current.country != country || current.name != name ||
                    current.sources.size >= 64) continue
                channels[id] = current.copy(sources = current.sources + source)
            } else {
                if (!localId.matches(id) || !titles.add(country to name.lowercase())) continue
                val logos = if (safe(logo)) listOf(logo) else emptyList()
                val aliases = if (regional) "Региональное ТВ" else "FAST $provider"
                channels[id] = Channel(id, name, aliases, country, listOf(category),
                    areas.map { Labels.region(it, it) }, Labels.zones(country, "", areas, emptyList()),
                    false, listOf(source), logos)
            }
            used.add(url)
        }
        return channels.values.toList()
    }
}

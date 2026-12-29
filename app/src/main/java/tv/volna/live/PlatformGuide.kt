package tv.volna.live

import java.text.Normalizer

/** A platform ID is scoped to one provider and one broadcast market. */
internal object PlatformGuide {
    private const val ROOT = "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/"
    private const val STREAM = "https://jmp2.uk/"

    // iptv-org files the channel under its country of origin, e.g. Avatar.de@GB.
    // Only the listed editions have been verified against a different market file.
    private val plutoEditions = mapOf(
        "AT" to setOf("DE", "BR"),
        "CA" to setOf("France", "BR", "LATAM"),
        "DE" to setOf("GB", "IT", "ES", "FR"),
        "ES" to setOf("FR", "IT"),
        "SE" to setOf("DK", "NO"),
        "US" to setOf("CA", "BR", "LatAm", "Spain", "Brazil", "France", "UK", "Germany", "Italy", "FR")
    )
    private fun market(edition: String) = when (edition) {
        "GB" -> "UK"
        "Brazil" -> "BR"
        "LatAm", "LATAM" -> "MX"
        "Spain" -> "ES"
        "France" -> "FR"
        "Germany", "DACH" -> "DE"
        "Italy" -> "IT"
        else -> edition
    }

    class Feed(val country: String, val url: String, private val prefix: String, private val idPattern: Regex) {
        fun serves(code: String) = country == code || (prefix == "plu-" &&
            plutoEditions[code].orEmpty().any { market(it) == country })

        private fun accepts(ch: Channel): Boolean {
            if (ch.restricted || ch.id.startsWith(PERSONAL)) return false
            val edition = ch.id.substringAfter('@', "")
            if (edition.isEmpty()) return ch.country == country
            if (market(edition) != country) return false
            return ch.country == country || (prefix == "plu-" && edition in plutoEditions[ch.country].orEmpty())
        }

        private fun sourceId(url: String): String? {
            if (!url.startsWith(STREAM + prefix)) return null
            val key = url.substring(STREAM.length + prefix.length)
            val id = if (prefix == "stvp-") key else {
                if (!key.endsWith(".m3u8")) return null
                key.removeSuffix(".m3u8")
            }
            return id.takeIf { idPattern.matches(it) }
        }

        fun appliesTo(ch: Channel) = accepts(ch) && ch.sources.any { sourceId(it.url) != null }

        fun index(channels: Collection<Channel>): Map<String, Channel> {
            val result = hashMapOf<String, Channel>()
            val conflicts = hashSetOf<String>()
            for (ch in channels) {
                if (!accepts(ch)) continue
                for (source in ch.sources) {
                    val id = sourceId(source.url) ?: continue
                    val prev = result.put(id, ch)
                    if (prev != null && prev.id != ch.id) conflicts.add(id)
                }
            }
            conflicts.forEach { result.remove(it) }
            return result
        }
    }

    private val byUrl = buildList {
        fun addMarkets(provider: String, markets: String, prefix: String, id: (String) -> String) {
            for (country in markets.split(' ')) {
                val market = if (country == "UK") "GB" else country
                val file = if (provider == "Roku") "all" else market.lowercase()
                add(Feed(country, "$ROOT$provider/$file.xml.gz", prefix, Regex(id(market))))
            }
        }
        addMarkets("SamsungTVPlus", "AT CA CH DE ES FR IN IT KR UK US", "stvp-") { "${it}[A-Z0-9]{6,24}" }
        addMarkets("Plex", "AU CA ES FR MX NZ UK", "plex-") { "[a-f0-9]{24}-[a-f0-9]{24}" }
        addMarkets("PlutoTV", "AR BR CA DE DK ES FR IT MX NO SE UK US", "plu-") { "[a-f0-9]{24}" }
        addMarkets("Roku", "US", "rok-") { "[a-f0-9]{32}" }
    }.associateBy { it.url }

    fun feed(url: String) = byUrl[url]
    fun hasPlatformId(ch: Channel) = ch.id.startsWith("Fast-") && ch.sources.any { it.url.startsWith(STREAM) }
    fun sources(country: String) = byUrl.values.filter { it.serves(country) }
        .sortedBy { it.country != country }.map { it.url }

    // Some platforms reassign an ID. The live display name must still identify the pinned channel.
    private val negativeOffset = Regex("""-(?=\d{1,2}\)?$)""")
    private fun title(value: String): String {
        val text = value.lowercase().replace("+", " plus ").replace("&", " and ").replace(negativeOffset, " minus ")
        // The catalogue transliterates Latin accents in e.g. Dokumentär and TeleFórmula.
        val form = if (text.all { it.code < 0x250 }) Normalizer.Form.NFKD else Normalizer.Form.NFKC
        return Normalizer.normalize(text, form).filter { it.isLetterOrDigit() }
    }

    fun matches(ch: Channel, displayName: String): Boolean {
        val name = title(displayName)
        if (name.isEmpty()) return false
        if (name == title(ch.name)) return true
        // Importer appends the market to the label. Never discard a time or language edition.
        val edition = ch.id.substringAfter('@', "")
        return edition.isNotEmpty() && ch.name.endsWith(" · $edition") &&
            name == title(ch.name.removeSuffix(" · $edition"))
    }
}

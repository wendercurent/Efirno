package tv.volna.live

internal fun publicFavourites(order: List<String>, favourites: Set<String>, byId: Map<String,Channel>) =
    (order + favourites).distinct().filter { it in favourites }.mapNotNull { byId[it] }.filterNot { it.restricted }

/** A short, explainable ranking. No network profile or retained per-show history. */
internal fun picks(channels: List<Channel>, guide: Schedule, at: Long, favourites: Set<String>,
                   recent: List<String>, byId: Map<String,Channel>): List<Channel> {
    val interests = mutableMapOf<String,Int>()
    fun count(id: String, weight: Int) {
        val c = byId[id]?.takeUnless { it.restricted } ?: return
        for (genre in c.genres) {
            if (genre != "other" && genre != "general")
                interests[genre] = (interests[genre] ?: 0) + weight
        }
    }
    favourites.forEach { count(it,3) }
    recent.take(12).forEachIndexed { index,id -> count(id,if (index < 4) 2 else 1) }
    return channels.mapNotNull { c ->
        if (c.restricted || guide.current(c.id,at) == null) return@mapNotNull null
        val score = (if (c.id in favourites) 15 else 0) + (if (c.id in recent) 4 else 0) +
            (c.genres.maxOfOrNull { interests[it] ?: 0 } ?: 0).coerceAtMost(12)
        if (score == 0) null else c to score
    }.sortedByDescending { it.second }.map { it.first }
}

internal fun bufferPlan(choice: BufferMode, rank: Int, stalls: Int, metered: Boolean): BufferMode = when {
    choice != BufferMode.AUTO -> choice
    rank >= 4 || stalls >= 2 -> BufferMode.SAFE
    !metered && rank == 0 && stalls == 0 -> BufferMode.FAST
    else -> BufferMode.AUTO
}

internal data class VoiceScore(val lang: String, val words: Int, val confidence: Double)

/** Vosk scores are a heuristic, not calibrated language probabilities. */
internal fun bestSpeech(scores: List<VoiceScore>): String? {
    if (scores.map { it.lang }.distinct().size < 2) return null
    val sorted = scores.filter { it.words >= 3 }.sortedByDescending { it.confidence }
    val first = sorted.firstOrNull() ?: return null
    if (first.confidence < .72) return null
    val second = sorted.getOrNull(1) ?: return first.lang
    val margin = first.confidence - second.confidence
    // On the same short audio sample, require substantially more recognised speech
    // as well as a better score before accepting a narrow confidence margin.
    val moreSpeech = first.confidence >= .80 && margin >= .05 && sorted.drop(1).all {
        first.words >= it.words + 3 && first.words * 3 >= it.words * 4
    }
    if (margin < .13 && !moreSpeech) return null
    return first.lang
}

internal class CaptionLog(private val capacity: Int = 60) {
    data class Line(val original: String, val translation: String, val speech: Boolean, val time: Long)
    private val entries = ArrayDeque<Line>()
    val rows get() = entries.toList()
    val available get() = entries.isNotEmpty()
    fun clear() = entries.clear()
    fun record(text: String, translation: String, speech: Boolean, time: Long) {
        val value = text.trim().take(640)
        if (value.isEmpty()) return
        val old = entries.firstOrNull()
        val same = old != null && old.speech == speech &&
            (old.original == value || speech && time-old.time in 0..4400 && value.startsWith(old.original + " "))
        if (same) entries.removeFirst()
        val result = if (translation.isBlank() && same && old?.original == value) old.translation else translation
        entries.addFirst(Line(value,result.take(900),speech,time))
        while (entries.size > capacity) entries.removeLast()
    }
}

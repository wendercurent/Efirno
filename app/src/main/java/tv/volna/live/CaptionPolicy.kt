package tv.volna.live

import java.util.Locale

/** A text renderer (notably HLS CEA-608) can be advertised but never send a cue. */
internal class CaptionSignal {
    var confirmed = false
        private set
    var displaying = false
        private set

    fun receive(hasContent: Boolean) {
        displaying = hasContent
        if (hasContent) confirmed = true
    }

    fun expire() {
        if (!displaying) confirmed = false
    }

    fun clear() {
        confirmed = false
        displaying = false
    }

    companion object {
        const val SILENCE_MS = 90_000L
        fun readable(text: CharSequence?) = text?.any {
            !it.isWhitespace() && it !in "\u200B\uFEFF\uFFFD"
        } == true
    }
}

internal fun captionLanguage(code: String?): String {
    val tag = code.orEmpty().trim().substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
    return when(tag) {
        "und", "zxx", "mul" -> ""
        "rus" -> "ru"
        "eng" -> "en"
        "kor" -> "ko"
        "ukr" -> "uk"
        "deu","ger" -> "de"
        "fra","fre" -> "fr"
        "spa" -> "es"
        "ita" -> "it"
        "tur" -> "tr"
        "por" -> "pt"
        "pol" -> "pl"
        "ara" -> "ar"
        "zho","chi" -> "zh"
        "jpn" -> "ja"
        "hin" -> "hi"
        else -> tag
    }
}

/** Prefer a matching language, then a real subtitle rendition over a generic CC placeholder. */
internal fun captionRank(language: String, preferred: String, embeddedCc: Boolean) = when {
    language == preferred && language.isNotEmpty() -> if (embeddedCc) 1 else 0
    !embeddedCc -> 2
    language.isNotEmpty() -> 3
    else -> 4
}

internal fun captionSource(voice: String?, override: String, track: String?) =
    captionLanguage(voice ?: override.ifBlank { track })

/** At most one translation in flight and one pending update. Only a growing
 * speech hypothesis may keep its own translated prefix while waiting. */
internal class CaptionLines {
    private var current = ""
    private var job = ""
    private var expired = false
    private var accepted = ""
    private var result = ""
    private var growing = false

    private fun matches(value: String) = value.isNotEmpty() &&
        (current == value || growing && current.startsWith("$value "))

    fun offer(original: String, speech: Boolean): String? {
        current = original
        growing = speech
        if (job.isNotEmpty() && !matches(job)) expired = true
        if (!matches(accepted)) { accepted = ""; result = "" }
        return next()
    }

    private fun next(): String? {
        if (job.isNotEmpty() || current.isEmpty() || current == accepted) return null
        expired = false
        job = current
        return job
    }

    fun complete(value: String): String? {
        if (!expired && matches(job)) {
            accepted = job
            result = value
        }
        job = ""
        return next()
    }

    val translated get() = result.isNotBlank()
    fun text(dual: Boolean) = when {
        !translated -> current
        dual && current != result -> "$current\n$result"
        else -> result
    }
}

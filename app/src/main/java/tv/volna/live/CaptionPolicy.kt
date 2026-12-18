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
    val tag = code.orEmpty().substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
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

package tv.volna.live

import java.net.URI

/** The index always refers to Channel.sources, including in the short list. */
internal data class SourceOption(
    val index: Int, val host: String, val height: Int, val format: String,
    val geo: Boolean, val intermittent: Boolean, val signal: Signal
) {
    val title get() = listOfNotNull(
        "№ ${index + 1}", if (height > 0) "${height}p" else null, format.ifEmpty { null }
    ).joinToString("  ·  ")

    val details get() = listOfNotNull(
        host.ifEmpty { null },
        if (geo) tr("Ограничения по стране","Region restricted") else null,
        if (intermittent) tr("По расписанию","Scheduled") else null
    ).joinToString(" · ")
}

internal fun sourceOptions(sources: List<Source>, signal: (Source) -> Signal) =
    sources.mapIndexed { index, src ->
        // Don't display credentials, paths, or access tokens from personal playlists.
        val host = runCatching { URI(src.url).host }.getOrNull().orEmpty()
        val format = when (liveMime(src.url)) {
            "application/x-mpegURL" -> "HLS"
            "application/dash+xml" -> "DASH"
            else -> ""
        }
        SourceOption(index, host, src.height, format, src.geo, src.intermittent, signal(src))
    }

/** Only the display order changes. Playback still applies its own failover policy. */
internal fun List<SourceOption>.shortlist(current: Int): List<SourceOption> {
    val result = mutableListOf(get(current))
    val remaining = filterNot { it.index == current }.toMutableList()
    while (result.size < 3 && remaining.isNotEmpty()) {
        val next = remaining.minWith(compareBy<SourceOption> {
            when (it.signal) {
                Signal.VIDEO -> 0
                Signal.RESPONDS -> 1
                Signal.UNKNOWN, Signal.CHECKING -> 2
                Signal.FAILED -> 3
            }
        }.thenBy { it.geo }.thenBy { it.intermittent }
            .thenBy { choice -> result.any { it.host == choice.host } }
            .thenBy { choice -> result.any { it.height == choice.height && it.format == choice.format } })
        result.add(next)
        remaining.remove(next)
    }
    return result
}

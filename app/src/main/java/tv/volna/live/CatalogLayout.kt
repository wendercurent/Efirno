package tv.volna.live

import android.content.Context
import kotlin.math.roundToInt

internal enum class CardSize(val width: Int) {
    AUTO(310), LARGE(390), MEDIUM(256), COMPACT(190);

    val title get() = when (this) {
        AUTO -> tr("Авто","Auto")
        LARGE -> tr("Крупные","Large")
        MEDIUM -> tr("Средние","Medium")
        COMPACT -> tr("Компактные","Compact")
    }

    companion object {
        const val KEY = "channelCardSize"
        fun saved(name: String?) = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

internal const val GRID_GAP = 10
internal fun Context.compactTvControls() = resources.configuration.screenHeightDp <= 620 &&
    resources.configuration.fontScale <= 1.15f
internal fun Context.tvActionHeight() = if (compactTvControls()) 38 else 44
internal data class CardLayout(val columns: Int, val style: CardSize)

/** Use the space left for the grid, in dp. Never shrink text to meet a column count. */
internal fun cardLayout(width: Int, fontScale: Float, size: CardSize): CardLayout {
    val scale = fontScale.coerceAtLeast(1f)
    val unit = (size.width * scale).roundToInt() + GRID_GAP
    val columns = ((width + GRID_GAP) / unit).coerceIn(1,8)
    val column = (width - GRID_GAP * (columns - 1)) / columns / scale
    val style = when {
        size == CardSize.COMPACT || column < 230 -> CardSize.COMPACT
        size == CardSize.MEDIUM || column < 305 -> CardSize.MEDIUM
        else -> CardSize.LARGE
    }
    return CardLayout(columns,style)
}

internal fun Context.catalogWidth(tv: Boolean, rail: Boolean): Int {
    val config = resources.configuration
    return config.screenWidthDp - (if (rail) 82 else 0) - 2 * catalogPadding(tv)
}

internal fun Context.catalogPadding(tv: Boolean) = when {
    !tv -> 16
    resources.configuration.screenWidthDp < 840 -> 16
    else -> 26
}

internal fun cardSizeLabel(size: CardSize, width: Int, scale: Float): String {
    val n = cardLayout(width,scale,size).columns
    return size.title + tr(" · $n в ряд"," · $n per row")
}

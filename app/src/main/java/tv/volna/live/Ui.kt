package tv.volna.live

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
internal val ink get() = if (Performance.style=="oled") Color.BLACK else Color.rgb(9, 12, 17)
internal val panel get() = if (Performance.style=="oled") Color.rgb(11,14,18) else Color.rgb(20, 26, 36)
internal val muted = Color.rgb(165, 181, 201)
internal val bright = Color.rgb(242, 247, 253)
internal val mint = Color.rgb(99, 230, 198)
internal val deep = Color.rgb(18, 60, 59)
internal fun Context.dp(n: Int) = (resources.displayMetrics.density * n + 0.5f).toInt()
internal fun Context.efirnoLogo() = ImageView(this).apply {
    contentDescription = tr("Эфирно", "Efirno")
    setImageResource(R.drawable.efirno_logo)
}

internal fun Context.shape(bg: Int, radius: Int = 14, border: Int = 0) = GradientDrawable().apply {
    cornerRadius = dp(radius).toFloat()
    setColor(bg)
    if (border != 0) setStroke(dp(2), border)
}
internal fun Context.states(bg: Int = panel, radius: Int = 14, grid: Boolean = false) =
    StateListDrawable().apply {
        fun state(attr: Int) = addState(intArrayOf(attr), shape(Color.rgb(26, 64, 69), radius, mint))
        state(android.R.attr.state_pressed)
        state(android.R.attr.state_focused)
        if (grid) state(android.R.attr.state_selected)
        addState(intArrayOf(), shape(bg, radius))
    }
internal fun Context.text(value: String, size: Int, color: Int = bright, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }
internal fun Context.line(vertical: Boolean = false) = LinearLayout(this).apply {
    orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}
internal fun LinearLayout.place(child: View, w: Int = WRAP, h: Int = WRAP, weight: Float = 0f,
                                left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
    addView(child, LinearLayout.LayoutParams(w, h, weight).apply {
        setMargins(context.dp(left), context.dp(top), context.dp(right), context.dp(bottom))
    })
}
internal fun View.padding(x: Int, y: Int = x) =
    setPadding(context.dp(x), context.dp(y), context.dp(x), context.dp(y))

internal fun Context.icon(res: Int, description: String, bg: Int = panel, tint: Int = bright,
                          click: () -> Unit): ImageView = ImageView(this).apply {
    setImageResource(res)
    scaleType = ImageView.ScaleType.FIT_CENTER
    setColorFilter(tint)
    contentDescription = description
    isFocusable = true
    padding(12)
    background = states(bg, 24)
    setOnClickListener { click() }
}
internal fun Context.action(label: String, click: () -> Unit) =
    text(label, 15, bright, true).apply {
        gravity = Gravity.CENTER
        padding(16, 9)
        minHeight = dp(44)
        background = states()
        isFocusable = true
        setOnClickListener { click() }
    }

private val swatches = arrayOf(
    intArrayOf(0xffed8167.toInt(), 0xffc63557.toInt()),
    intArrayOf(0xff499afa.toInt(), 0xff234db4.toInt()),
    intArrayOf(0xff9078f5.toInt(), 0xff573db1.toInt()),
    intArrayOf(0xff22c7ad.toInt(), 0xff047583.toInt()),
    intArrayOf(0xfffdaa38.toInt(), 0xffd24b12.toInt()),
    intArrayOf(0xff4aabf1.toInt(), 0xff165d9b.toInt()),
    intArrayOf(0xffde649f.toInt(), 0xff952764.toInt()),
    intArrayOf(0xff7c99b6.toInt(), 0xff3f536e.toInt())
)
private val words = Regex("""[\p{L}\d]+""")
private fun initials(name: String): String {
    val parts = words.findAll(name.substringBefore(" · ")).take(2).map { it.value }.toList()
    if (parts.isEmpty()) return "TV"
    return when {
        parts.size > 1 -> parts.first().take(1) + parts.last().take(if (parts.last().first().isDigit()) 2 else 1)
        else -> parts.first().take(if (parts.first().length <= 3) 3 else 2)
    }.uppercase()
}

internal class ChannelBadge(context: Context, private val logos: Logos) : FrameLayout(context) {
    private val fallback = context.text("", 18, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val image = ImageView(context).apply { padding(5) }
    init {
        addView(fallback, MATCH, MATCH)
        addView(image, MATCH, MATCH)
    }
    fun bind(c: Channel) {
        fallback.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            swatches[(c.id.substringBefore('@').hashCode() and Int.MAX_VALUE) % swatches.size]).apply {
            cornerRadius = context.dp(12).toFloat()
        }
        fallback.text = if (c.restricted) "" else initials(c.name)
        logos.bind(image, c)
    }
}

class ChannelGrid(private val context: Context, private val logos: Logos, private val health: StreamHealth, private val favorite: (Channel) -> Unit, private val more: (Channel) -> Unit) : BaseAdapter() {
    var channels = emptyList<Channel>()
    internal var reception: Reception? = null
    var guideMode=false
    var shows = emptyMap<String, Show>()
    var favorites = emptySet<String>()
    override fun getCount() = channels.size
    override fun getItem(position: Int) = channels[position]
    override fun getItemId(position: Int) = position.toLong()

    private inner class Tile : LinearLayout(context) {
        val badge = ChannelBadge(context, logos)
        val name = context.text("", 16, bright, true)
        val programme = context.text("", 14).apply {
            isSingleLine=false;maxLines=2;ellipsize=TextUtils.TruncateAt.END
        }
        val signal = context.text("", 12, mint, true).apply { visibility = GONE }
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(mint)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xff3d5064.toInt())
        }
        val info = context.text("", 12, muted)
        val quality = context.text("", 11, mint, true).apply {
            padding(6, 3)
            background = context.shape(deep, 6)
        }
        lateinit var channel: Channel
        val heart = context.icon(R.drawable.ic_heart, tr("В избранное", "Add to favourites"), 0) { favorite(channel) }.apply {
            isFocusable = false
        }
        val menu = context.icon(R.drawable.ic_more, tr("Опции канала", "Channel options"), 0,muted) { more(channel) }.apply {
            isFocusable=false
        }
        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            background = context.states(panel, 16, true)
            layoutParams = AbsListView.LayoutParams(MATCH, context.dp(108))
            setPadding(context.dp(12), 0, context.dp(3), 0)
            place(badge, context.dp(60), context.dp(48))
            val center = context.line(true).apply {
                place(context.line().apply {
                    place(name, 0, WRAP, 1f)
                    place(quality, left = 5)
                }, MATCH)
                place(programme, MATCH, top = 4)
                place(context.line().apply {
                    place(signal, right = 7)
                    place(info, 0, WRAP, 1f)
                }, MATCH, top = 5)
                place(progress, MATCH, context.dp(4), top = 6)
            }
            place(center, 0, WRAP, 1f, 12, right = 6)
            place(context.line(true).apply {
                place(heart,context.dp(44),context.dp(44))
                place(menu,context.dp(44),context.dp(44))
            })
        }
        fun updateSignal() {
            val c = channel
            val state = if (c.restricted) Signal.UNKNOWN else health.signal(c)
            val r=reception
            val record=r?.record(c)
            val now=System.currentTimeMillis()
            val label = when {
                state==Signal.FAILED -> tr("Нет ответа","No signal")
                record?.reliable(now)==true -> tr("Надёжный","Reliable")
                record?.confirmed(now)==true -> tr("Стабильно","Stable")
                state==Signal.UNKNOWN && r?.frame(c)?.confirmed(now)==true -> tr("Есть видео","Video found")
                record!=null && record.failures>1 && record.lastFailure>record.time && now-record.lastFailure in 0..900000 ->
                    tr("Нестабильно","Unstable")
                else -> when (state) {
                Signal.VIDEO -> if (c.sources.any { reception?.priority(it) in listOf(0,1) }) tr("Стабильно","Stable")
                    else tr("Есть видео","Video found")
                Signal.RESPONDS -> tr("Есть сигнал", "Signal found")
                Signal.CHECKING -> tr("Проверка…", "Checking…")
                Signal.FAILED -> tr("Нет ответа", "No signal")
                Signal.UNKNOWN -> ""
                }
            }
            val text = if (reception?.captions(c) == true) "CC  $label" else label
            if (signal.text == text) return
            signal.text = text
            signal.visibility = if (signal.text.isEmpty()) GONE else VISIBLE
            signal.setTextColor(when (state) {
                Signal.FAILED -> 0xffffb578.toInt()
                Signal.CHECKING -> muted
                else -> mint
            })
        }

        fun updateTitle() {
            val title = shows[channel.id]?.displayTitle ?: return
            if (programme.text != title) programme.text = title
        }

        fun bind(c: Channel) {
            if (!::channel.isInitialized || channel !== c) {
                channel = c
                badge.bind(c)
                name.text = c.name
            }
            val show = shows[c.id]
            val now = System.currentTimeMillis()
            val live = show?.onAir(now) == true
            val title = show?.displayTitle ?: run {
                val location = c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country)
                listOfNotNull(Labels.category(c.genres.first()), location,
                    c.zones.firstOrNull()?.let { Labels.zone(it, c.country) }).joinToString("  ·  ")
            }
            if (programme.text != title) programme.text = title
            programme.setTextColor(if (show != null) bright else muted)
            programme.textSize = if (show == null) 13f else 14f
            progress.visibility = if (live) VISIBLE else GONE
            if (live) progress.progress = ((now - show.start) * 100 / (show.end - show.start)).toInt()
            updateSignal()
            info.text = when {
                live -> show.hours() + "  ·  " + ((show.end-now+59999)/60000) + tr(" мин"," min")
                show != null -> tr("Позже · ", "Later · ") + show.hours()
                c.restricted -> tr("Требуется PIN", "PIN required")
                c.sources.size == 1 -> tr("1 источник", "1 source")
                else -> tr("Источников · ", "Sources · ") + c.sources.size
            }
            quality.visibility = if (guideMode || c.bestHeight > 0) VISIBLE else GONE
            quality.text = when {
                guideMode && live -> tr("ЭФИР","LIVE")
                guideMode -> show?.hours()?.substringBefore('–').orEmpty()
                c.bestHeight >= 2160 -> "4K"
                c.bestHeight >= 1080 -> "FHD"
                c.bestHeight >= 720 -> "HD"
                else -> "SD"
            }
            val liked = c.id in favorites
            heart.setImageResource(if (liked) R.drawable.ic_liked else R.drawable.ic_heart)
            heart.setColorFilter(if (liked) mint else muted)
            heart.contentDescription = if (liked) tr("Из избранного", "Remove from favourites") else tr("В избранное", "Add to favourites")
        }
    }

    // A signal or translation update leaves the list and scroll position unchanged.
    fun refreshVisible(grid: GridView, titles: Boolean = false) {
        if (grid.visibility != View.VISIBLE) return
        for (i in 0 until grid.childCount) {
            val tile = grid.getChildAt(i) as? Tile ?: continue
            if (titles) tile.updateTitle() else tile.updateSignal()
        }
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        ((convertView as? Tile) ?: Tile()).apply { bind(getItem(position)) }
}

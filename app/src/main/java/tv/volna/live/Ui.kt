package tv.volna.live

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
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
internal val mint get() = Appearance.color
internal val deep get() = Appearance.tint(0xff041220.toInt(),20)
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
        fun state(attr: Int) = addState(intArrayOf(attr), shape(Appearance.tint(0xff0a1524.toInt(),22), radius, mint))
        state(android.R.attr.state_pressed)
        state(android.R.attr.state_focused)
        if (grid) state(android.R.attr.state_selected)
        addState(intArrayOf(), shape(bg, radius))
    }
// Keep the filled accent for the remote's current target. A section can stay
// active while the user moves the focus to a different one.
internal fun focusColors(normal: Int) = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_focused),intArrayOf(android.R.attr.state_pressed),intArrayOf()),
    intArrayOf(ink,ink,normal)
)
internal fun Context.focusBackground(base: Int, radius: Int, activeSection: Boolean = false) =
    StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused),shape(mint,radius))
        addState(intArrayOf(android.R.attr.state_pressed),shape(bright,radius))
        val normal = if (!activeSection) shape(base,radius) else
            LayerDrawable(arrayOf(shape(base,radius),shape(mint,2))).apply {
                setLayerSize(1,dp(3),dp(26))
                setLayerGravity(1,Gravity.START or Gravity.CENTER_VERTICAL)
                setLayerInsetLeft(1,dp(1))
            }
        addState(intArrayOf(),normal)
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

internal class ChannelBadge(context: Context, private val logos: Logos, small: Boolean = false) : FrameLayout(context) {
    private var boundChannel: Channel? = null
    private val fallback = context.text("", if (small) 13 else 18, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val image = ImageView(context).apply { padding(if (small) 3 else 5) }
    init {
        addView(fallback, MATCH, MATCH)
        addView(image, MATCH, MATCH)
    }
    fun bind(c: Channel) {
        if (boundChannel === c) return
        boundChannel = c
        fallback.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            swatches[(c.id.substringBefore('@').hashCode() and Int.MAX_VALUE) % swatches.size]).apply {
            cornerRadius = context.dp(12).toFloat()
        }
        fallback.text = if (c.restricted) "" else initials(c.name)
        logos.bind(image, c)
    }
}

// Keep times and source counts readable when the signal label appears or text is enlarged.
private class ChannelDetail(context: Context) : TextView(context) {
    private var full = ""
    private var short = ""

    init {
        textSize = 12f
        setTextColor(muted)
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    fun bind(label: String, compact: String = label) {
        if (full == label && short == compact) return
        full = label
        short = compact
        contentDescription = full
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fits = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ||
            paint.measureText(full) <= MeasureSpec.getSize(widthMeasureSpec)
        val value = if (fits) full else short
        if (text != value) text = value
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

class ChannelGrid(private val context: Context, private val logos: Logos, private val health: StreamHealth,
                  private val favorite: (Channel) -> Unit, private val more: (Channel) -> Unit,
                  private val tv: Boolean = false) : BaseAdapter() {
    var channels = emptyList<Channel>()
    internal var reception: Reception? = null
    var guideMode=false
    var cards = false
    internal var cardStyle = CardSize.LARGE
    var shows = emptyMap<String, Show>()
    var favorites = emptySet<String>()
    override fun getCount() = channels.size
    override fun getItem(position: Int) = channels[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getViewTypeCount() = CardSize.entries.size
    override fun getItemViewType(position: Int) = if (cards) cardStyle.ordinal else 0

    private inner class Tile(val style: CardSize?) : LinearLayout(context) {
        val card = style != null
        val dense = style == CardSize.MEDIUM || style == CardSize.COMPACT
        val compact = style == CardSize.COMPACT
        val badge = ChannelBadge(context, logos, dense).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val name = context.text("", if (compact) 15 else if (card && !dense) 17 else 16, bright, true).apply {
            if (!dense && (card || resources.configuration.fontScale >= 1.15f)) {
                isSingleLine = false
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        }
        val programme = context.text("", if (card && !dense) 15 else 14).apply {
            if (!dense) { isSingleLine=false;maxLines=2;ellipsize=TextUtils.TruncateAt.END }
        }
        val signal = context.text("", 12, mint, true).apply {
            visibility = GONE
            padding(5,1)
        }
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(mint)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xff3d5064.toInt())
        }
        val info = ChannelDetail(context)
        val sources = if (card && !dense) ChannelDetail(context) else null
        val remaining = if (card && !dense) context.text("", 12, muted) else null
        val quality = context.text("", 11, mint, true).apply {
            padding(6, if (card) 2 else 3)
            background = context.shape(if (card) 0x18ffffff else deep, 6)
            if (card) setTextColor(bright)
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
            when {
                dense -> buildDenseCard()
                card -> buildCard()
                else -> buildListRow()
            }
        }

        private fun buildDenseCard() {
            val inset = if (compact) 3 else 6
            val target = context.dp(if (!tv) 44 else if (compact) 32 else 38)
            val top = maxOf(target, name.lineHeight + context.dp(4))
            val bottom = maxOf(target, programme.lineHeight + maxOf(info.lineHeight,signal.lineHeight) + context.dp(5))
            val gap = if (compact) 2 else 5
            orientation = VERTICAL
            layoutParams = AbsListView.LayoutParams(MATCH, top + bottom + context.dp(2 * inset + gap + 3))
            setPadding(context.dp(if (compact) 9 else 11),context.dp(inset),context.dp(3),context.dp(inset))
            heart.padding(if (compact && tv) 8 else 10)
            menu.padding(if (compact && tv) 8 else 10)
            place(context.line().apply {
                place(badge,context.dp(if (compact) 34 else 44),context.dp(if (compact) 26 else 32))
                place(name,0,WRAP,1f,left=7)
                place(heart,target,target)
            },MATCH,top)
            place(context.line().apply {
                place(context.line(true).apply {
                    place(programme,MATCH)
                    place(context.line().apply {
                        place(info,0,WRAP,1f)
                        place(signal,left=3)
                    },MATCH,top=2)
                },0,WRAP,1f)
                place(menu,target,target)
            },MATCH,bottom,top=gap)
            // A separate track cannot push the time or signal off the row.
            place(progress,MATCH,context.dp(3),right=6)
        }

        private fun buildCard() {
            // GridView positions a row by its last child. Reserve the same two lines
            // for every title, even while guide data and translations are arriving.
            val inset = if (tv) 4 else 8
            val gap = if (tv) 1 else 4
            val headerHeight = maxOf(context.dp(54), name.lineHeight * 2 +
                maxOf(quality.lineHeight + context.dp(4),signal.lineHeight + context.dp(2)) + context.dp(2))
            val bodyHeight = programme.lineHeight * 2 + context.dp(gap) + info.lineHeight
            layoutParams = AbsListView.LayoutParams(MATCH, headerHeight + bodyHeight + context.dp(gap + 2 * inset))
            orientation = VERTICAL
            setPadding(context.dp(14), context.dp(inset), context.dp(4), context.dp(inset))
            place(context.line().apply {
                place(badge, context.dp(62), context.dp(48))
                place(context.line(true).apply {
                    place(name, MATCH)
                    place(context.line().apply {
                        place(quality, right = 7)
                        place(requireNotNull(sources), 0, WRAP, 1f)
                        place(signal, left = 5)
                    }, MATCH, top = 2)
                }, 0, WRAP, 1f, left = 12)
                place(heart, context.dp(48), context.dp(48))
            }, MATCH, headerHeight)
            place(context.line().apply {
                place(context.line(true).apply {
                    place(programme, MATCH, 0, 1f)
                    place(context.line().apply {
                        place(info)
                        place(progress, 0, context.dp(4), 1f, left = 10, right = 10)
                        place(requireNotNull(remaining))
                    }, MATCH, top = gap)
                }, 0, MATCH, 1f)
                place(menu, context.dp(48), context.dp(48))
            }, MATCH, bodyHeight, top = gap)
        }

        private fun buildListRow() {
            val textHeight = name.lineHeight * name.maxLines + programme.lineHeight * 2 +
                info.lineHeight + context.dp(36)
            layoutParams = AbsListView.LayoutParams(MATCH, maxOf(context.dp(104), textHeight))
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
                place(heart,context.dp(48),context.dp(48))
                place(menu,context.dp(48),context.dp(48))
            })
        }
        fun updateSignal() {
            val c = channel
            val state = if (c.restricted) Signal.UNKNOWN else health.signal(c)
            val r=reception
            val record=r?.record(c)
            val now=System.currentTimeMillis()
            val status = signalBadge(state,record,now,
                state == Signal.UNKNOWN && r?.frame(c)?.confirmed(now) == true,
                state == Signal.VIDEO && c.sources.any { (r?.priority(it) ?: 2) in 0..1 })
            val label = if (!dense) status.label else when (status) {
                SignalBadge.RESPONDS -> tr("Сигнал","Signal")
                SignalBadge.VIDEO -> tr("Видео","Video")
                SignalBadge.CHECKING -> tr("Проверка","Checking")
                else -> status.label
            }
            val text = if (r?.captions(c) == true) "CC  $label" else label
            signal.contentDescription = status.label
            if (signal.text == text) return
            signal.text = text
            signal.visibility = if (text.isEmpty()) GONE else VISIBLE
            if (text.isEmpty()) return
            val color = when (status) {
                SignalBadge.FAILED, SignalBadge.UNSTABLE -> 0xffffb578.toInt()
                SignalBadge.CHECKING, SignalBadge.NONE -> muted
                else -> mint
            }
            signal.setTextColor(color)
            signal.background = context.shape((color and 0xffffff) or 0x1a000000,6)
            when (status) {
                SignalBadge.RESPONDS -> signal.symbol(R.drawable.ic_signal,color,13)
                SignalBadge.VIDEO -> signal.symbol(R.drawable.ic_play,color,12)
                SignalBadge.STABLE, SignalBadge.RELIABLE -> signal.symbol(R.drawable.ic_check,color,13)
                else -> signal.setCompoundDrawables(null,null,null,null)
            }
            if (compact) signal.setCompoundDrawables(null,null,null,null)
            signal.compoundDrawablePadding = context.dp(3)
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
            val location = if (show == null) listOfNotNull(
                c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country),
                c.zones.firstOrNull()?.let { Labels.zone(it, c.country) }
            ).filter { it.isNotBlank() }.joinToString("  ·  ") else ""
            val title = show?.displayTitle ?: if (card) Labels.category(c.genres.first())
                else listOf(Labels.category(c.genres.first()), location).filter { it.isNotBlank() }.joinToString("  ·  ")
            if (programme.text != title) programme.text = title
            programme.setTextColor(if (show != null || card) bright else muted)
            if (!card) programme.textSize = if (show == null) 13f else 14f
            progress.visibility = if (live) VISIBLE else GONE
            if (live) progress.progress = ((now - show.start) * 100 / (show.end - show.start)).toInt()
            updateSignal()
            val size = c.sources.size
            sources?.bind(Labels.sourceCount(size), tr("$size ист.", "×$size"))
            if (live) {
                val minutes = (show.end - now + 59999) / 60000
                val hours = show.hours()
                remaining?.text = tr("ещё $minutes мин", "$minutes min left")
                info.bind(if (card) hours else hours + "  ·  " + minutes + tr(" мин", " min"), hours)
            } else {
                remaining?.text = ""
                when {
                    show != null -> info.bind(tr("Позже · ", "Later · ") + show.hours(), show.hours())
                    c.restricted -> info.bind(tr("Требуется PIN", "PIN required"))
                    card -> info.bind(location)
                    else -> info.bind(Labels.sourceCount(size), tr("$size ист.", "×$size"))
                }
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
            heart.contentDescription = (if (liked) tr("Из избранного", "Remove from favourites")
                else tr("В избранное", "Add to favourites")) + " · " + c.name
            menu.contentDescription = tr("Опции канала", "Channel options") + " · " + c.name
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
        (convertView as? Tile ?: Tile(cardStyle.takeIf { cards })).apply { bind(getItem(position)) }
}

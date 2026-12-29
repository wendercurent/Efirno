package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.ceil

internal enum class ChannelTool(val icon: Int) {
    LAYOUT(R.drawable.ic_channels), FILTERS(R.drawable.ic_find), SIGNAL(R.drawable.ic_signal),
    DEVICE(R.drawable.ic_check), STARTED(R.drawable.ic_play), CAPTIONS(R.drawable.ic_cc),
    TOUR(R.drawable.ic_shuffle);

    val title get() = when (this) {
        LAYOUT -> tr("Вид каналов","Channel layout")
        FILTERS -> tr("Фильтры","Filters")
        SIGNAL -> tr("Сигнал","Signal")
        DEVICE -> Shelf.DEVICE.title
        STARTED -> Shelf.STARTED.title
        CAPTIONS -> tr("Были субтитры","Seen with CC")
        TOUR -> tr("Вокруг света","World tour")
    }
}

internal data class PanelLayout(
    val order: List<ChannelTool> = ChannelTool.entries,
    val visible: Set<ChannelTool> = setOf(ChannelTool.LAYOUT,ChannelTool.FILTERS,ChannelTool.SIGNAL,ChannelTool.DEVICE),
    val bottom: Boolean = false
) {
    fun move(tool: ChannelTool, delta: Int): PanelLayout {
        val next = order.toMutableList()
        val index = next.indexOf(tool)
        if (index < 0 || index + delta !in next.indices) return this
        next.add(index + delta, next.removeAt(index))
        return copy(order = next)
    }

    fun toggle(tool: ChannelTool) = copy(visible = if (tool in visible) visible - tool else visible + tool)

    fun encode() = order.joinToString(",") { (if (it in visible) "" else "-") + it.name } +
        if (bottom) ":bottom" else ":top"

    companion object {
        fun decode(value: String?): PanelLayout {
            if (value.isNullOrBlank()) return PanelLayout()
            val parsed = linkedMapOf<ChannelTool,Boolean>()
            for (token in value.substringBefore(':').split(',')) {
                val tool = ChannelTool.entries.find { it.name == token.removePrefix("-") } ?: continue
                if (tool !in parsed) parsed[tool] = !token.startsWith('-')
            }
            if (parsed.isEmpty()) return PanelLayout()
            return PanelLayout(parsed.keys.toList() + ChannelTool.entries.filterNot { it in parsed },
                parsed.filterValues { it }.keys, value.substringAfter(':',"") == "bottom")
        }
    }
}

internal data class PanelButton(val tool: ChannelTool, val label: String, val active: Boolean)

/** Keep the More button reachable even with large text or a mini player next to the grid. */
internal fun fittingTools(layout: PanelLayout, widths: Map<ChannelTool,Int>, available: Int,
                          active: Set<ChannelTool>): Set<ChannelTool> {
    var left = available
    val result = mutableSetOf<ChannelTool>()
    for (tool in layout.order.sortedBy { it !in active }) {
        if (tool !in layout.visible) continue
        val width = widths[tool] ?: continue
        if (width <= left) {
            result.add(tool)
            left -= width
        }
    }
    return result
}

internal class ChannelPanel(
    private val host: Activity, private val tv: Boolean, private val prefs: SharedPreferences,
    changeRegion: () -> Unit, search: () -> Unit,
    private val select: (ChannelTool) -> Unit,
    private val more: (List<PanelButton>) -> Unit
) : LinearLayout(host) {
    private val prefKey = if (tv) "channelPanel.tv" else "channelPanel.phone"
    var layout = PanelLayout.decode(prefs.getString(prefKey,null))
        private set
    private val logo = host.efirnoLogo()
    private val region = host.text("",14,mint,true).apply {
        symbol(R.drawable.ic_pin,mint,15)
        compoundDrawablePadding = context.dp(4)
    }
    val count = host.text("",12,muted)
    val location = host.line(true).apply {
        background = context.states(0,10)
        isFocusable = true
        setOnClickListener { changeRegion() }
        padding(7,0)
        place(region,MATCH)
        place(count,MATCH,top=1)
    }
    private val divider = View(host).apply { setBackgroundColor(0x35495769) }
    private val shortcuts = host.line()
    private val buttons = ChannelTool.entries.associateWith { tool ->
        button(tool.title,tool.icon) { select(tool) }.apply { tag = tool }
    }
    private val overflow = button(tr("Ещё","More"),R.drawable.ic_more) {
        more(items.filter { buttons.getValue(it.tool).visibility != VISIBLE })
    }
    val next = host.text("",13,muted).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        padding(8,0)
    }
    private val clock = TextClock(host).apply {
        textSize = 15f
        setTextColor(bright)
        format12Hour = "HH:mm"
        format24Hour = "HH:mm"
    }
    private val magnifier = host.icon(R.drawable.ic_search,tr("Поиск","Search"),0,bright,search)
    private var items = emptyList<PanelButton>()
    private var searching = false
    private var active = emptySet<ChannelTool>()
    private val gap = host.dp(if (tv) 6 else 5)
    private val actionHeight = host.dp(if (tv) host.tvActionHeight() else 44)

    init {
        gravity = Gravity.CENTER_VERTICAL
        orientation = HORIZONTAL
        padding(0,if (tv && !host.compactTvControls()) 4 else 2)
        place(logo,host.dp(94),host.dp(42),right=8)
        if (tv) place(location,host.dp(128),host.dp(48))
        place(divider,host.dp(1),host.dp(24),left=5,right=12)
        place(shortcuts)
        place(overflow,WRAP,actionHeight)
        place(next,0,WRAP,1f)
        place(clock,left=12,right=4)
        place(magnifier,host.dp(44),host.dp(44))
        bindOrder()
    }

    private fun button(label: String, icon: Int, click: () -> Unit) = host.action(label,click).apply {
        textSize = if (tv) 14f else 13f
        padding(if (tv) 10 else 7,0)
        symbol(icon,muted,if (tv) 17 else 16)
        compoundDrawablePadding = context.dp(if (tv) 6 else 4)
        background = context.states(panel,12)
    }

    private fun bindOrder() {
        shortcuts.removeAllViews()
        for (tool in layout.order) shortcuts.place(buttons.getValue(tool),WRAP,actionHeight,
            right = if (tv) 6 else 5)
    }

    fun bind(place: String, searching: Boolean, entries: List<PanelButton>) {
        if (region.text != place) {
            region.text = place
            location.contentDescription = tr("Сменить регион","Change region") + " · " + place
        }
        if (items == entries && this.searching == searching) return
        this.searching = searching
        items = entries
        active = entries.filter { it.active }.mapTo(mutableSetOf()) { it.tool }
        for ((tool,label,on) in entries) {
            val button = buttons.getValue(tool)
            val color = if (on) mint else bright
            button.text = when {
                !tv && tool == ChannelTool.LAYOUT -> tr("Вид","View")
                !tv && tool == ChannelTool.SIGNAL && !on -> tool.title
                else -> label
            }
            button.contentDescription = when {
                tool == ChannelTool.SIGNAL -> tr("Проверка и фильтр сигнала","Signal checks and filter") + " · " + label
                on && tool != ChannelTool.FILTERS -> tr("Снять фильтр","Clear filter") + " · " + label
                tool == ChannelTool.LAYOUT -> tool.title + " · " + label
                else -> label
            }
            button.setTextColor(color)
            button.symbol(if (on && tool != ChannelTool.FILTERS && tool != ChannelTool.SIGNAL) R.drawable.ic_close else tool.icon,
                if (on) mint else muted,if (tv) 17 else 16)
            button.compoundDrawablePadding = host.dp(if (tv) 6 else 4)
            button.background = host.states(if (on) deep else panel,12)
        }
        requestLayout()
    }

    private fun TextView.naturalWidth() =
        maxOf(minimumWidth, ceil(paint.measureText(text.toString())).toInt() + compoundPaddingLeft + compoundPaddingRight)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val header = tv && !searching
        if (tv) location.appear(header)
        divider.appear(header && w >= host.dp(530))
        magnifier.appear(header)
        // Reserve enough space for progress without sacrificing the fourth shortcut.
        val locationWidth = (maxOf(region.naturalWidth(),if(header && w>=host.dp(750)) host.dp(120) else 0) + host.dp(16))
            .coerceIn(host.dp(104),host.dp(188))
            .coerceAtMost(w / 4)
        if (tv) location.layoutParams.width = locationWidth
        var room = w - overflow.naturalWidth() - host.dp(3)
        if (header) room -= locationWidth + host.dp(44)
        if (divider.visibility == VISIBLE) room -= host.dp(18)
        val widths = items.associate { it.tool to buttons.getValue(it.tool).naturalWidth() + gap }
        val shown = fittingTools(layout,widths,room,active)
        // Keep user-selected actions ahead of decorative chrome on smaller TVs.
        room -= shown.sumOf { widths.getValue(it) }
        val clockWidth = clock.naturalWidth() + host.dp(16)
        clock.appear(header && w >= host.dp(780) && room >= clockWidth)
        if (clock.visibility == VISIBLE) room -= clockWidth
        logo.appear(header && w >= host.dp(880) && room >= host.dp(102))
        if (logo.visibility == VISIBLE) room -= host.dp(102)
        val hiddenActive = active.any { it !in shown }
        if (overflow.isSelected != hiddenActive) {
            overflow.isSelected = hiddenActive
            overflow.setTextColor(if (hiddenActive) mint else bright)
            overflow.background = host.states(if (hiddenActive) deep else panel,12)
        }
        var moveFocus = false
        for ((tool,button) in buttons) {
            if (button.isFocused && tool !in shown) moveFocus = true
            button.appear(tool in shown)
        }
        shortcuts.appear(shown.isNotEmpty())
        // Keep a weighted spacer even when the programme title doesn't fit.
        next.visibility = if (header && room >= host.dp(140))
            VISIBLE else INVISIBLE
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
        if (moveFocus) post { if (isShown) overflow.requestFocus() }
    }

    fun atStart(view: View?) = view != null && view === (if (location.isShown) location
        else layout.order.map { buttons.getValue(it) }.firstOrNull { it.isShown } ?: overflow)

    fun focus(tool: ChannelTool? = null) {
        (tool?.let { buttons[it] }?.takeIf { it.isShown } ?: overflow).requestFocus()
    }

    fun focusFirst() = focus(layout.order.firstOrNull { buttons.getValue(it).isShown })

    fun openMenu() = overflow.performClick()

    fun save(value: PanelLayout) {
        layout = value
        prefs.edit().putString(prefKey,value.encode()).apply()
        bindOrder()
    }
}

internal fun Activity.editChannelPanel(initial: PanelLayout, save: (PanelLayout) -> Unit): AlertDialog {
    var draft = initial
    lateinit var prompt: AlertDialog
    val body = line(true).apply { background = shape(ink,18); padding(16,12) }
    val rows = line(true)
    val labels = mutableListOf<TextView>()
    val up = mutableListOf<ImageView>()
    val down = mutableListOf<ImageView>()
    val edges = line()
    fun draw() {
        for (i in 0..1) {
            val selected = draft.bottom == (i == 1)
            (edges.getChildAt(i) as TextView).apply {
                isSelected = selected
                setTextColor(if (selected) mint else bright)
                background = states(if (selected) deep else panel,12)
                if (selected) symbol(R.drawable.ic_check,mint,16)
                else setCompoundDrawables(null,null,null,null)
            }
        }
        draft.order.forEachIndexed { i, tool ->
            val visible = tool in draft.visible
            labels[i].apply {
                text = tool.title
                symbol(if (visible) R.drawable.ic_check else R.drawable.ic_more,if (visible) mint else muted,18)
                setTextColor(if (visible) bright else muted)
                contentDescription = tool.title + " · " + if (visible)
                    tr("Перенести в «Ещё»","Move to More") else tr("Показать на панели","Show on panel")
            }
            up[i].contentDescription = tr("Выше","Move up") + " · " + tool.title
            down[i].contentDescription = tr("Ниже","Move down") + " · " + tool.title
        }
    }
    body.place(line().apply {
        place(text(tr("Панель каналов","Channel panel"),19,bright,true),0,WRAP,1f)
        place(action(tr("Сбросить","Reset")) { draft = PanelLayout(); draw() }.apply {
            padding(9,0); textSize = 14f; background = states(0); setTextColor(muted)
        })
    },MATCH)
    for (bottom in listOf(false,true)) {
        val label = if (bottom) tr("Снизу","Bottom") else tr("Сверху","Top")
        edges.place(action(label) { draft = draft.copy(bottom = bottom); draw() },
            0,WRAP,1f,left = if (bottom) 6 else 0)
    }
    body.place(edges,MATCH,top=6)
    body.place(text(tr("Галочка оставляет кнопку на панели. Остальные доступны в «Ещё».",
        "Checked buttons stay on the panel. Find the rest under More."),14,muted).apply {
        isSingleLine = false
    },MATCH,top=12,bottom=6)
    for (i in draft.order.indices) {
        val row = line()
        val label = action("") { draft = draft.toggle(draft.order[i]); draw() }.apply {
            padding(10,4)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = false
            maxLines = 2
            background = states(panel,10)
        }
        labels.add(label)
        row.place(label,0,WRAP,1f)
        for (delta in listOf(-1,1)) {
            val arrows = if (delta < 0) up else down
            val target = i + delta
            val arrow = icon(R.drawable.ic_down,"") {
                draft = draft.move(draft.order[i], delta)
                draw()
                if (arrows[i].isFocused) {
                    val next = arrows[target]
                    (if (next.isEnabled) next else labels[target]).requestFocus()
                }
            }.apply {
                if (delta < 0) rotation = 180f
                if (target !in draft.order.indices) {
                    isEnabled = false
                    isFocusable = false
                    alpha = 0.22f
                }
            }
            arrows.add(arrow)
            row.place(arrow,dp(44),dp(44),left=5)
        }
        rows.place(row,MATCH,top=4)
    }
    body.place(ScrollView(this).apply { addView(rows,MATCH,WRAP) },MATCH,WRAP,1f)
    body.place(line().apply {
        place(action(tr("Отмена","Cancel")) { prompt.dismiss() },0,WRAP,1f)
        place(action(tr("Готово","Done")) { prompt.dismiss(); save(draft) }.apply {
            setTextColor(mint); background = states(deep,12)
        },0,WRAP,1f,left=6)
    },MATCH,top=12)
    draw()
    prompt = panelDialog(body,520)
    edges.getChildAt(if (initial.bottom) 1 else 0).requestFocus()
    return prompt
}

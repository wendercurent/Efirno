package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.text.*
import android.view.*
import android.view.inputmethod.*
import android.widget.*

internal fun TextView.symbol(id: Int, tint: Int = mint, size: Int = 20, top: Boolean = false) {
    val icon = context.getDrawable(id)!!.mutate()
    icon.setTint(tint)
    icon.setBounds(0,0,context.dp(size),context.dp(size))
    setCompoundDrawables(if (top) null else icon, if (top) icon else null, null, null)
    compoundDrawablePadding = context.dp(if (top) 3 else 9)
}

internal fun View.appear(state: Boolean) { visibility = if (state) View.VISIBLE else View.GONE }

@Suppress("DEPRECATION")
internal fun Activity.panelDialog(body: View, size: Int = 560): AlertDialog {
    val d = AlertDialog.Builder(this).setView(body).create()
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    d.show()
    d.window?.apply {
        clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        setLayout(minOf(dp(size), resources.displayMetrics.widthPixels - dp(16)), WRAP)
    }
    return d
}

internal fun Activity.input(hintText: String, onChange: (String) -> Unit): EditText =
    EditText(this).apply {
        hint = hintText
        isSingleLine = true
        setTextColor(bright)
        setHintTextColor(muted)
        textSize = 16f
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        background = states(panel, 13)
        padding(12, 8)
        symbol(R.drawable.ic_search, muted)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s.toString())
        })
    }

internal fun genreIcon(id: String) = when(id) {
    "movies", "series", "classic", "animation", "entertainment" -> R.drawable.ic_film
    "kids", "family", "comedy" -> R.drawable.ic_kids
    "music", "culture" -> R.drawable.ic_music
    "sports", "auto" -> R.drawable.ic_sports
    "news", "business", "public", "general" -> R.drawable.ic_news
    "travel", "outdoor", "documentary", "education", "science" -> R.drawable.ic_globe
    else -> R.drawable.ic_channels
}

internal class FiltersPanel(
    private val a: Activity, private val tv: Boolean, private val channels: List<Channel>,
    private val restricted: Boolean, private var f: Filters, private val track: (AlertDialog) -> Unit,
    private val apply: (Filters) -> Unit
) {
    private lateinit var dialog: AlertDialog
    private val raw = channels.filter { it.restricted == restricted }
    private fun scope() = raw.filter { f.country.isBlank() || it.country == f.country }
    private fun show(body: View) {
        dialog = a.panelDialog(body)
        track(dialog)
    }
    private fun top(label: String, back: (() -> Unit)? = null) = with(a) {
        line().apply {
            if (back != null) place(icon(R.drawable.ic_back, tr("Назад", "Back"), 0) { dialog.dismiss(); back() }, dp(44),dp(44))
            place(text(label, 21, bright, true), 0, WRAP, 1f)
            place(icon(R.drawable.ic_close,tr("Закрыть", "Close"),0) { dialog.dismiss() },dp(46),dp(46))
        }
    }

    private fun finish(result: Filters) { dialog.dismiss(); apply(result) }
    fun location(): Unit = with(a) {
        val box = line(true).apply { padding(16, 10) }
        box.place(top(tr("Мой регион", "My region")), MATCH)
        val options = line(true)
        fun row(label: String, value: String, iconId: Int, click: () -> Unit) {
            options.place(line().apply {
                isFocusable = true
                background = states(panel)
                padding(14, 8)
                place(text(label, 14, muted, true).apply { symbol(iconId) })
                place(text(value, 15, bright, true).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL },0,WRAP,1f,8)
                place(ImageView(a).apply { setImageResource(R.drawable.ic_nextarrow); setColorFilter(muted) },dp(16),dp(16),left=5)
                setOnClickListener { dialog.dismiss(); click() }
            }, MATCH, dp(54),top=7)
        }
        val set = scope()
        val zones = set.asSequence().filter { f.region.isEmpty() || f.region in it.regions }.flatMap { it.zones.asSequence() }.toSet()
        row(tr("Страна", "Country"), Labels.country(f.country).ifBlank { tr("Все страны", "All countries") }, R.drawable.ic_globe) { select(0) }
        if (f.country.isNotEmpty() && set.any { it.regions.isNotEmpty() })
            row(tr("Регион", "Region"), Labels.area(f.region).ifEmpty { tr("Все регионы", "All regions") }, R.drawable.ic_pin) { select(1) }
        if (zones.isNotEmpty() && f.country.isNotBlank())
            row(tr("Время эфира", "Feed time"), if (f.zone.isEmpty()) tr("Все пояса", "All zones") else Labels.zone(f.zone, f.country), R.drawable.ic_guide) { select(2) }
        if (f.region.isNotEmpty()) {
            options.place(CheckBox(a).apply {
                text = if (f.country == "RU") tr("Показывать и федеральные каналы", "Include national channels") else tr("Включать общие каналы", "Include national channels")
                setTextColor(bright)
                isChecked = f.national
                setOnCheckedChangeListener { _,yes -> f = f.copy(national = yes) }
            },MATCH,dp(52))
        }
        options.place(text(tr("Время в программе указано по часам устройства.", "Listings use the time zone of this device."),13,muted).apply {
            isSingleLine = false
        },MATCH,top=12,bottom=8)
        box.place(ScrollView(a).apply { addView(options) },MATCH,WRAP,1f)
        box.place(line().apply {
            place(action(tr("Вся страна", "Nationwide")) { finish(f.copy(region="",zone="",national=false)) }.apply { padding(5) },0,dp(48),1f)
            place(action(tr("Применить", "Apply")) { finish(f) }.apply { background=states(deep);setTextColor(mint);padding(4) },0,dp(48),1f,left=8)
        },MATCH,top=10,bottom=4)
        show(box)
        if (tv) options.getChildAt(0)?.requestFocus()
    }

    private data class Item(val id: String, val label: String, val key: String, val count: Int)
    fun browseCountries(open: (String) -> Unit) = select(0,open)

    private fun select(kind: Int, browse: ((String) -> Unit)? = null): Unit = with(a) {
        val set = scope()
        val rows = when (kind) {
            0 -> (if (browse == null) raw else raw.filter(Channel::inWorldCatalog))
                .groupBy { it.country }
            1 -> set.flatMap { c -> c.regions.map { it to c } }.groupBy({ it.first }, { it.second })
            else -> set.filter { f.region.isEmpty() || f.region in it.regions }
                .flatMap { c -> c.zones.map { it to c } }.groupBy({ it.first }, { it.second })
        }
        val now = System.currentTimeMillis()
        val current = listOf(f.country, f.region, f.zone)[kind]
        val all = listOf(tr("Все страны", "All countries"), tr("Все регионы", "All regions"), tr("Все часовые пояса", "All time zones"))[kind]
        val options = rows.map { (id, entries) ->
            val label = when(kind) {
                0 -> Labels.country(id)
                1 -> Labels.area(id)
                else -> Geography.timeLabel(id, f.country, now)
            }
            val key = when (kind) {
                0 -> Geography.countryKey(id)
                1 -> Geography.key(id, label + " " + entries.map { it.name.substringAfter(" · ", "") }.distinct().joinToString(" "))
                else -> Geography.key(label, id + " " + Labels.zone(id, f.country))
            }
            Item(id,label,key,entries.size)
        }.sortedWith(compareBy<Item> { it.id != current }
            .thenBy { if (kind == 2) it.id.removePrefix("UTC").substringBefore(':').toIntOrNull() ?: 0 else 0 }
            .thenBy { (it.label.firstOrNull() ?: ' ') !in 'А'..'я' }.thenBy { it.label })
        val first = Item("",all,Geography.key(all),if (kind == 0) raw.size else set.size)
        var visible = listOf(first) + options
        val list = ListView(a).apply { dividerHeight=0; isFocusable=true }
        val data = object : BaseAdapter() {
            override fun getCount() = visible.size
            override fun getItem(i: Int) = visible[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val entry = visible[i]
                val chosen = entry.id == current
                return text(entry.label + (if (kind == 2 || entry.id.isEmpty()) "" else "    ·    " + entry.count),
                    16, if (chosen) mint else bright,chosen).apply {
                    background = states(if (chosen) deep else Color.TRANSPARENT,11,true)
                    padding(12,8)
                    minHeight=dp(52)
                    isSingleLine=false
                    maxLines=2
                    symbol(if(chosen) R.drawable.ic_check else if(kind==2) R.drawable.ic_guide else R.drawable.ic_pin,
                        if(chosen) mint else muted,18)
                }
            }
        }
        list.adapter=data
        val box = line(true).apply { padding(12, 8) }
        val title = if (browse != null) top(tr("Каналы мира","World TV"))
            else top(listOf(tr("Страна", "Country"),tr("Регион", "Region"),tr("Время эфира", "Feed time"))[kind], ::location)
        box.place(title, MATCH)
        val no = text(tr("Нет совпадений. Попробуйте другое название.", "No matches. Try another name."),15,muted).apply {
            isSingleLine=false; padding(12,16); gravity=Gravity.CENTER
        }
        val searchBox = input(listOf(tr("Страна или код", "Country or code"),tr("Город или область", "City or region"),tr("Город или пояс", "City or time zone"))[kind]) {
            val query = searchTerms(it)
            visible = if(query.isEmpty()) listOf(first) + options else options.filter { item -> matchesTerms(item.key,query) }
            data.notifyDataSetChanged()
            list.setSelection(0)
        }
        fun chooseItem(index: Int) {
            val key = visible.getOrNull(index)?.id ?: return
            if (browse != null) {
                dialog.dismiss()
                browse(key)
                return
            }
            f = when (kind) {
                0 -> if (key == f.country) f else f.copy(country=key,region="",zone="",national=false)
                1 -> Geography.region(set,f,key,f.national)
                else -> f.copy(zone=key)
            }
            dialog.dismiss()
            location()
        }
        list.setOnItemClickListener { _,_,index,_ -> chooseItem(index) }
        searchBox.setOnEditorActionListener { _,_,_ ->
            (getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchBox.windowToken,0)
            if (visible.size == 1) chooseItem(0)
            else if (visible.isNotEmpty()) { list.requestFocus(); list.setSelection(0) }
            true
        }
        val back = icon(R.drawable.ic_back, tr("Назад", "Back"), 0) { dialog.dismiss(); if (browse == null) location() }
        val close = icon(R.drawable.ic_close, tr("Закрыть", "Close"), 0) { dialog.dismiss() }
        val searchRow = line().apply {
            place(back,dp(46),dp(46))
            place(searchBox,0,dp(46),1f)
            place(close,dp(46),dp(46))
        }
        box.place(searchRow,MATCH)
        // The soft keyboard can leave less than 110 dp above it in landscape.
        fun layoutHeader(compact: Boolean) {
            title.appear(!compact)
            back.appear(compact)
            close.appear(compact)
            box.padding(12,if (compact) 0 else 8)
        }
        layoutHeader(resources.configuration.screenHeightDp < 420 && !tv)
        box.place(FrameLayout(a).apply {
            addView(list,MATCH,MATCH); addView(no,MATCH,MATCH); list.emptyView=no
        },MATCH,dp(390),1f)
        show(box)
        val pickerWindow = dialog.window
        pickerWindow?.setBackgroundDrawable(shape(ink, 20))
        fun adjust() {
            val screen = a.resources.configuration
            val width = minOf(dp(560), dp(screen.screenWidthDp - 16))
            if (pickerWindow?.attributes?.width != width) pickerWindow?.setLayout(width, WRAP)
            val compact = !tv && (screen.screenHeightDp < 420 || box.height in 1 until dp(200))
            if (compact != (back.visibility == View.VISIBLE)) layoutHeader(compact)
        }
        // A floating dialog can keep its old measured size across a rotation.
        val onRotation = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> adjust() }
        a.window.decorView.addOnLayoutChangeListener(onRotation)
        dialog.setOnDismissListener { a.window.decorView.removeOnLayoutChangeListener(onRotation) }
        box.viewTreeObserver.addOnGlobalLayoutListener { adjust() }
        adjust()
        dialog.setOnKeyListener { _, code, event ->
            if (code != KeyEvent.KEYCODE_BACK) false else {
                if (event.action == KeyEvent.ACTION_UP) { dialog.dismiss(); if (browse == null) location() }
                true
            }
        }
        if (tv) list.requestFocus() else {
            searchBox.requestFocus()
            searchBox.postDelayed({
                if (searchBox.isAttachedToWindow) (getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(searchBox,InputMethodManager.SHOW_IMPLICIT)
            },140)
        }
    }

    fun genres(online: (Channel) -> Boolean) = with(a) {
        val box = line(true).apply { padding(14, 9) }
        box.place(top(tr("Фильтры", "Filters")), MATCH)
        val options = line(true)
        val quick = line()
        val chips = listOf(tr("Есть сигнал", "Signal found"), tr("HD и выше", "HD and up")).map { label ->
            action(label) {}.apply {
                padding(4,4); textSize = 14f
                quick.place(this,0,dp(46),1f,right=4)
            }
        }
        options.place(quick,MATCH,bottom=12)
        options.place(text(tr("Жанры", "Genres"),18,bright,true),MATCH,bottom=4)
        val base = scope()
        val order = listOf("movies","series","kids","sports","music","news","documentary","entertainment")
        val scoped = f.copy(genres=emptySet(),onlineOnly=false,minHeight=0,query="",guideOnly=false,favoritesOnly=false)
        val available = base.filter { scoped.matches(it,restricted,emptySet()) }
        val ids = (available.flatMap { it.genres } + f.genres).toSet().sortedWith(compareBy<String> {
            order.indexOf(it).takeIf { n -> n>=0 } ?: 99
        }.thenBy { Labels.category(it) })
        val applyButton = action(tr("Показать", "Show")) { finish(f) }.apply {
            background=states(deep);setTextColor(mint);padding(4,0)
        }
        val controls=mutableMapOf<String,TextView>()
        fun refresh() {
            val matches = available.filter { it.bestHeight >= f.minHeight && (!f.onlineOnly || online(it)) }
            val counts = matches.asSequence().flatMap { it.genres.asSequence() }.groupingBy { it }.eachCount()
            val n = matches.count { c -> f.genres.isEmpty() || c.genres.any { it in f.genres } }
            applyButton.text = if(f.onlineOnly) tr("Проверить", "Check") else tr("Показать · ", "Show · ") + n
            chips.forEachIndexed { index, t ->
                val selected = if(index==0) f.onlineOnly else f.minHeight != 0
                t.setTextColor(if (selected) mint else muted)
                t.background=states(if (selected) deep else panel)
            }
            controls.forEach { (id,t) ->
                val selected=id in f.genres
                val count=counts[id] ?: 0
                t.isEnabled=selected || count>0 || f.onlineOnly
                t.alpha=if(t.isEnabled) 1f else 0.38f
                val genre = when (id) {
                    "documentary" -> tr("Док. кино", "Documentary")
                    "entertainment" -> tr("Развлечения", "Entertainment")
                    else -> Labels.category(id)
                }
                t.text = genre + (if (genre.length >= 10) "\n" else "  ·  ") + count
                t.background=states(if(selected) deep else panel,12)
                t.setTextColor(if (selected) mint else bright)
                t.symbol(if (selected) R.drawable.ic_check else genreIcon(id), if(selected) mint else muted,18)
            }
        }
        chips[0].setOnClickListener { f=f.copy(onlineOnly=!f.onlineOnly);refresh() }
        chips[1].setOnClickListener { f=f.copy(minHeight=if(f.minHeight==0) 720 else 0);refresh() }
        val columns = if (resources.configuration.screenWidthDp < 345) 1 else 2
        ids.chunked(columns).forEach { group ->
            val row=line()
            for(id in group) {
                val control=action("") {
                    f=f.copy(genres=if(id in f.genres) f.genres-id else f.genres+id)
                    refresh()
                }.apply {
                    isSingleLine=false;maxLines=2;gravity=Gravity.CENTER_VERTICAL;padding(8,4);textSize=if(resources.configuration.screenWidthDp<400) 13f else 14f
                    setOnKeyListener { _,code,event ->
                        if (code==KeyEvent.KEYCODE_DPAD_RIGHT && id==group.last()) {
                            if(event.action==KeyEvent.ACTION_DOWN) applyButton.requestFocus()
                            true
                        } else false
                    }
                }
                controls[id]=control
                row.place(control,0,dp(56),1f,right=4)
            }
            if (group.size<columns) row.place(View(a),0,1,1f)
            options.place(row,MATCH,top=5)
        }
        box.place(ScrollView(a).apply {addView(options)},MATCH,WRAP,1f)
        box.place(line().apply {
            place(action(tr("Сбросить", "Reset")) { finish(f.copy(genres=emptySet(),onlineOnly=false,minHeight=0)) }.apply {padding(5)},0,dp(48),0.8f)
            place(applyButton,0,dp(48),1.2f,left=8)
        },MATCH,top=10,bottom=4)
        refresh()
        show(box)
        if (tv) chips.first().requestFocus()
    }
}

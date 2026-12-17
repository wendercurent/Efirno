package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.media3.common.util.UnstableApi
import java.net.URI
import java.util.concurrent.Executors

@UnstableApi
class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("volna", MODE_PRIVATE) }
    private val repository by lazy { Repository(applicationContext) }
    private val logos by lazy { Logos(this) }
    private val health = StreamHealth {
        if (::screen.isInitialized && !screen.full && !isDestroyed) {
            if (filters.onlineOnly && tab != 0) render(false) else {
                adapter.notifyDataSetChanged()
                updateCount()
            }
        }
    }
    private val tv get() = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
        Configuration.UI_MODE_TYPE_TELEVISION || intent.hasCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER)
    private var filters = Filters()
    private var favorites = setOf<String>()
    private var channels = emptyList<Channel>()
    private var adultSection = false
    private var refreshing = false
    private var active = false
    private var session = 0
    private var pending: List<Channel>? = null
    private var dialog: AlertDialog? = null
    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private lateinit var grid: GridView
    private lateinit var adapter: ChannelGrid
    private lateinit var count: TextView

    private lateinit var content: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var navigation: LinearLayout
    private lateinit var sections: List<TextView>
    private lateinit var location: TextView
    private lateinit var optionStrip: HorizontalScrollView
    private lateinit var options: LinearLayout
    private lateinit var homePage: HomePage
    private lateinit var empty: TextView
    private lateinit var lock: ImageView
    private lateinit var search: EditText
    private lateinit var toolbar: LinearLayout
    private lateinit var screen: WatchScreen
    private val epgWorker = Executors.newSingleThreadExecutor()
    private var schedule = Schedule()
    private var guideBusy = false
    private var guideAttempt = 0L
    private var tab = 0
    private var guideTime = 0L
    private var subset: Shelf? = null
    private var mine = ""
    private var playbackList = emptyList<Channel>()
    private var byId = emptyMap<String, Channel>()
    private val library by lazy { Library(prefs) }
    private var recent = emptyList<String>()
    private var ordered = emptyList<String>()
    private var lastStrip = ""
    private var returnTab = 0
    private var waiting: Reminder? = null
    private var launchId: String? = null
    private var expanded = false
    private val searching get() = toolbar.visibility != View.VISIBLE
    private val useRail get() = tv || resources.configuration.screenWidthDp >= 720 ||
        (resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp < 480)
    private val pad get() = if (tv) 26 else 16
    private val checkVisible = Runnable {
        if (active && !adultSection && !screen.full && autoCheck() && health.total - health.completed <= 12) {
            if (tab == 0) health.check(homePage.featured) else {
                val first = grid.firstVisiblePosition.coerceAtLeast(0)
                val end = minOf(first+12,adapter.count)
                if(first<end) health.check(adapter.channels.subList(first,end))
            }
        }
    }
    private val tick = object: Runnable {
        override fun run() {
            if (screen.visible) screen.refreshInfo()
            if (!screen.full) render(false)
            if (!adultSection && autoCheck()) loadGuide()
            main.postDelayed(this,30000)
        }
    }

    private fun savedFilters() = Filters(country = prefs.getString("country","RU").orEmpty(),
        region = prefs.getString("region","").orEmpty(), zone=prefs.getString("zone","").orEmpty(),
        national = prefs.getBoolean("national",false))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        filters = savedFilters()
        recent=library.read("recent")
        ordered=library.read("order")
        launchId=intent.getStringExtra("channel")
        root = FrameLayout(this)
        home = line(true)
        root.addView(home, MATCH, MATCH)
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            home.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            if (::screen.isInitialized && screen.mini) root.post { reserveMini() }
            insets
        }
        buildHome()
        empty.text = "Открываем каталог…"
        screen = WatchScreen(this, root, logos, health, ::backToGrid, ::zap, ::toggleFavorite, ::chooseSource, ::quality, ::similar, ::toggleMini, ::record, ::programmes)
        screen.player.limit = prefs.getInt("limit", 0)
        setContentView(root)
        resize()
        render()
        worker.execute {
            val result = runCatching { repository.load() }
            main.post {
                if (isDestroyed) return@post
                result.onSuccess {
                    applyChannels(it)
                    if (repository.due()) refresh(false)
                }.onFailure {
                    android.util.Log.e("Volna", "Catalogue load failed", it)
                    empty.text = "Не удалось открыть список. Обновите каталог в настройках."
                    refresh(true)
                }
            }
        }
    }


    private fun buildHome() {
        toolbar=line().apply {padding(0,3)}
        toolbar.place(efirnoLogo(),dp(115),dp(48),right=4)
        location=action("") { picker().location() }.apply {
            textSize=13f; padding(6,0);setTextColor(mint)
            gravity=Gravity.CENTER_VERTICAL
            symbol(R.drawable.ic_pin,mint,16)
            compoundDrawablePadding=dp(4)
            background=states(0)
        }
        toolbar.place(location,0,dp(48),1f)
        if(tv) toolbar.place(TextClock(this).apply {
            setTextColor(muted);textSize=16f;format12Hour="HH:mm";format24Hour="HH:mm"
        },right=12)
        lock=icon(R.drawable.ic_lock,"Закрыть раздел",deep,mint) { relock() }.apply { appear(false) }
        toolbar.place(lock,dp(44),dp(44))
        toolbar.place(icon(R.drawable.ic_search,"Поиск",0) { showSearch(true) },dp(46),dp(46))
        toolbar.place(icon(R.drawable.ic_tune,"Настройки",0) { settings() },dp(46),dp(46))

        search=input("Канал, фильм или сериал") {
            filters=filters.copy(query=searchTerms(it))
            render()
        }.apply {
            setOnFocusChangeListener { _, _ -> if (::screen.isInitialized && searching) updateStrip() }
            setOnEditorActionListener { _,_,_ ->
                keyboard(false)
                if(this@MainActivity.filters.onlineOnly) checkGroup(false)
                if(adapter.count>0) grid.requestFocus() else empty.requestFocus()
                true
            }
        }
        val find=line().apply {
            visibility=View.GONE
            padding(0,5)
            place(search,0,dp(48),1f)
            if(!tv || packageManager.hasSystemFeature("android.hardware.microphone"))
                place(icon(R.drawable.ic_mic,"Голосовой поиск",0,mint) { voice() },dp(46),dp(46))
            place(icon(R.drawable.ic_close,"Закрыть поиск",0) { showSearch(false) },dp(46),dp(46))
        }
        sections=listOf("Главная","Каналы","Программа","Моё").mapIndexed { i,name ->
            action(name) {
                if (searching) hideSearch()
                setTab(i)
            }.apply {
                setOnKeyListener { _,code,event ->
                    if(tv && code==KeyEvent.KEYCODE_DPAD_RIGHT && event.action==KeyEvent.ACTION_DOWN) {
                        if(tab!=i) performClick()
                        focusContent()
                        true
                    } else false
                }
            }
        }
        navigation=line()
        options=line()
        optionStrip=rail(options)
        count=text("",12,muted,true).apply { gravity=Gravity.CENTER_VERTICAL; }
        adapter=ChannelGrid(this,logos,health,::toggleFavorite,::menu)
        grid = GridView(this).apply {
            adapter = this@MainActivity.adapter
            setPadding(0, dp(2), 0, dp(20))
            clipToPadding = false
            verticalSpacing = dp(9)
            horizontalSpacing = dp(10)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            setOnItemClickListener { _, _, pos, _ -> openResult(pos) }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) {
                    if (state == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) queueChecks()
                }
                override fun onScroll(v: AbsListView, first: Int, count: Int, total: Int) {
                    if (count > 0) queueChecks()
                }
            })
            setOnItemLongClickListener { _, _, pos, _ -> menu(this@MainActivity.adapter.getItem(pos)); true }
        }

        empty=text("",16,muted).apply {
            isSingleLine=false;gravity=Gravity.CENTER;padding(15)
            background=states(0);isFocusable=true
            setOnClickListener {
                when {
                    tab==2 && !schedule.hasCurrent(System.currentTimeMillis()) -> loadGuide(true)
                    this@MainActivity.filters.onlineOnly -> checkGroup(true)
                    searching -> showSearch(false)
                    tab==3 -> setTab(1)
                    subset!=null -> setTab(1)
                    else -> { filtersReset();render() }
                }
            }
        }
        homePage=HomePage(this,logos,::openChannel,::menu,{ genres ->
            filters=savedFilters().copy(genres=genres)
            setTab(1)
        },{ shelf ->
            filters=savedFilters()
            subset=shelf
            tab=1
            render()
            focusContent()
        })
        val deck=FrameLayout(this).apply {
            addView(grid,MATCH,MATCH)
            addView(empty,MATCH,MATCH)
            addView(homePage.scroll,MATCH,MATCH)
        }
        content=line(true).apply {
            place(toolbar,MATCH)
            place(find,MATCH)
            place(optionStrip,MATCH,bottom=3)
            place(deck,MATCH,0,1f)
        }
        bar=line(true)
        home.place(bar,MATCH,0,1f)
    }

    private fun resize() {
        val rail=useRail
        bar.removeAllViews()
        navigation.removeAllViews()
        bar.orientation=if(rail) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        navigation.orientation=if(rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        navigation.background=shape(0xff10151e.toInt(),0)
        navigation.gravity=if(rail) Gravity.CENTER_VERTICAL else Gravity.CENTER
        navigation.padding(if(rail) 6 else 3, 5)
        sections.forEach { t ->
            if(rail) navigation.place(t,MATCH,dp(if(resources.configuration.screenHeightDp<385) 56 else if(tv && expanded) 58 else 66),bottom=5)
            else navigation.place(t,0,dp(54),1f)
            if(tv) t.setOnFocusChangeListener { _,_ ->
                navigation.post {
                    val open=navigation.hasFocus()
                    if(expanded!=open) {
                        expanded=open
                        navigation.layoutParams=navigation.layoutParams.apply {width=dp(if(open) 174 else 82)}
                        updateNav()
                    }
                }
            }
        }
        if(rail) {
            bar.place(navigation,dp(if (tv && expanded) 174 else 82), MATCH)
            bar.place(content,0,MATCH,1f)
        } else {
            bar.place(content,MATCH,0,1f)
            bar.place(navigation,MATCH)
        }
        reserveMini()
        lastStrip=""
    }

    private fun reserveMini() {
        val w=resources.configuration.screenWidthDp
        val wide=w>=740 || (w>=600 && resources.configuration.screenHeightDp<480)
        val mini=screen.mini
        val reserve=if(mini && wide) dp((w*0.4f).toInt()) else 0
        content.setPadding(dp(pad),dp(if(tv) 8 else 1),dp(pad)+reserve,if(mini && !wide) dp(122) else 0)
        grid.numColumns=if(mini) 1 else ((w-(if(useRail) 82 else 0))/344).coerceIn(1,4)
        if(mini) screen.positionMini(root.width,root.height,home.paddingTop,home.paddingBottom,if(useRail)0 else dp(65))
    }

    private fun toggleMini() {
        if(adultSection || !screen.visible) return
        val mini=!screen.mini
        home.appear(mini)
        screen.compact(mini)
        reserveMini()
        if(mini) {
            if(tab==0) tab=1
            render(false)
            focusContent()
        }
    }

    private fun focusContent() {
        if (screen.full) return
        if(tab==0) homePage.first?.requestFocus()
        else if(adapter.count==0) empty.requestFocus() else grid.requestFocus()
    }

    private fun updateNav() {
        navigation.appear(!adultSection && !searching)
        sections.forEachIndexed { index,v ->
            val selected=index==tab
            val color=if(selected) mint else muted
            val large=tv && expanded
            v.textSize=if(large) 16f else if(resources.configuration.screenWidthDp<360) 10f else 11f
            v.padding(if(large) 12 else 0,1)
            v.gravity=if(large) Gravity.CENTER_VERTICAL else Gravity.CENTER
            v.background=states(if(selected) deep else 0,14)
            v.setTextColor(color)
            v.symbol(listOf(R.drawable.ic_home,R.drawable.ic_channels,R.drawable.ic_guide,R.drawable.ic_mine)[index],color,22,!large)
        }
    }

    override fun onConfigurationChanged(config:Configuration) {
        super.onConfigurationChanged(config)
        resize()
        screen.resize()
        render(false)
        root.post { reserveMini() }
    }

    private fun keyboard(open: Boolean) {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (open) search.post { manager.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        else manager.hideSoftInputFromWindow(search.windowToken, 0)
    }


    private fun hideSearch() {
        toolbar.appear(true)
        (search.parent as View).appear(false)
        tab=returnTab
        search.setText("")
        keyboard(false)
    }

    private fun showSearch(open:Boolean) {
        if(open) {
            returnTab=tab
            tab=1
            subset=null
            toolbar.appear(false)
            (search.parent as View).appear(true)
            render()
            search.requestFocus()
            keyboard(true)
            if(!adultSection) loadGuide()
        } else {
            hideSearch()
            render()
            if(tv) focusContent()
        }
    }

    @Suppress("DEPRECATION")
    private fun voice() {
        if(adultSection) {message("В закрытом разделе доступен только ввод с клавиатуры"); return}
        val request=android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"ru-RU")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"Название канала или передачи")
        try { startActivityForResult(request,341) }
        catch (_:Exception) { message("На устройстве нет службы распознавания речи");keyboard(true) }
    }

    @Deprecated("Legacy Android speech recognizer activity")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==341) {
            if (resultCode==RESULT_OK && !adultSection) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                if (!searching) showSearch(true)
                search.setText(it)
                search.setSelection(it.length)
                keyboard(false)
            }
        }
    }

    private fun applyChannels(result: List<Channel>) {
        channels = result
        byId=channels.associateBy { it.id }
        if (channels.none { !it.restricted && it.country == filters.country }) filters = Filters(country="")
        if(filters.region.isNotEmpty() && channels.none {it.country==filters.country && filters.region in it.regions}) filters=Filters(country=filters.country)
        render()
        launchChannel()
        if (tv && toolbar.visibility == View.VISIBLE && !grid.hasFocus() && !screen.full && dialog?.isShowing != true)
            focusContent()
        queueChecks()
        loadGuide(network = autoCheck())
    }

    private fun refresh(manual: Boolean) {
        if (refreshing) { if (manual) message("Обновление уже идёт"); return }
        refreshing = true
        if (manual) message("Обновляем каталог в фоне")
        worker.execute {
            val result = runCatching { repository.refresh() }
            main.post {
                if (isDestroyed) return@post
                refreshing = false
                result.onSuccess {
                    if (screen.visible) pending = it else applyChannels(it)
                    if (manual) message("Каталог обновлён")
                    if (!adultSection && !screen.visible && (manual || autoCheck())) checkGroup(manual)
                }.onFailure {
                    if (manual) message("Не удалось обновить. Сохранён прежний каталог.")
                }
            }
        }
    }


    private fun filtersReset() {
        filters=filters.copy(genres=emptySet(),
            onlineOnly=false,minHeight=0,category="")
    }
    private fun picker()=FiltersPanel(this,tv,channels,adultSection,filters,{ dialog=it }) { result ->
        val changed=result.country!=filters.country || result.zone!=filters.zone || result.region!=filters.region ||
            result.national!=filters.national
        filters=result
        if(changed) {
            subset=null
            if(!adultSection) prefs.edit().putString("country",result.country).putString("region",result.region)
                .putString("zone",result.zone).putBoolean("national",result.national).apply()
            if(tab==3) tab=1
            if(scope(result).isEmpty()) filtersReset()
        }
        render()
        if(filters.onlineOnly) checkGroup(false)
    }

    private fun good(c:Channel) = when(health.signal(c)) {
        Signal.RESPONDS,Signal.VIDEO -> true
        else -> false
    }

    private fun scope(f:Filters): List<Channel> {
        val simple=f.copy(query="",guideOnly=false,onlineOnly=false,favoritesOnly=false)
        val rows=channels.filter { it.restricted==adultSection && simple.matches(it,adultSection,favorites) }
        return if(f.national && f.region.isNotBlank()) rows.sortedBy { f.region !in it.regions } else rows
    }

    private fun byShelf(base: List<Channel>, kind:Shelf,now:Long):List<Channel> =
        when(kind) {
            Shelf.RECENT -> recent.mapNotNull { byId[it] }.filter { !it.restricted }
            Shelf.POPULAR -> base
            Shelf.MOVIES -> base.filter { "movies" in it.genres || "series" in it.genres }
                .sortedBy { schedule.current(it.id,now)==null }
            Shelf.LOCAL -> if(filters.region.isEmpty()) base.filter { it.regions.isNotEmpty() }
                else base.filter { filters.region in it.regions }
            Shelf.LIVE -> base.filter { schedule.current(it.id,now)!=null }
            else -> base.mapNotNull { c -> schedule.shelf(c,kind,now)?.let { c to it } }
                .sortedBy { (_,s) -> when(kind) {
                    Shelf.HOUR -> s.end
                    Shelf.STARTED -> -s.start
                    else -> s.start
                } }.map { it.first }
        }

    private fun setTab(index:Int) {
        tab=index
        subset=null
        guideTime=0
        if(!adultSection && (index==0 || index==3)) filters=savedFilters()
        if(index==2) loadGuide()
        render()
        if(index==0) homePage.scroll.post { homePage.scroll.scrollTo(0,0) }
        if(tv && !navigation.hasFocus()) focusContent()
    }

    private fun updateStrip() {
        val f=filters
        val key=listOf(tab,subset,mine,f.genres,f.minHeight,f.onlineOnly,guideTime,searching,adultSection,if(tab==2) System.currentTimeMillis()/3600000L else 0L).joinToString()
        optionStrip.appear(tab!=0 && !(searching && resources.configuration.screenHeightDp < 420 && search.hasFocus()))
        if(lastStrip==key) return
        lastStrip=key
        val previous = options.indexOfChild(options.focusedChild)
        options.removeAllViews()
        fun chip(label:String, selected:Boolean=false, iconId:Int=0, click:()->Unit) {
            options.place(action(label,click).apply {
                padding(12,5);textSize=14f
                if(iconId!=0) symbol(iconId,if(selected) mint else muted,18)
                background=states(if(selected) deep else panel,12)
                setTextColor(if(selected) mint else bright)
            }, WRAP,dp(45),right=7)
        }
        if(adultSection) {
            chip("Закрыть 18+",true,R.drawable.ic_lock) { relock() }
        } else if(tab==3) {
            if (mine.startsWith("list:")) {
                chip(mine.drop(5).take(22),true,R.drawable.ic_channels) { collections(null) }
                chip("Удалить") { deleteList() }
            }
            chip("Избранное",mine=="",R.drawable.ic_heart) { mine="";render() }
            chip("История",mine=="history") { mine="history";render() }
            chip("Подборки",mine.startsWith("list:")) { collections(null) }
            chip("Напоминания",false,R.drawable.ic_bell) { reminders() }
            if(mine=="history" && recent.isNotEmpty()) chip("Очистить") {
                dialog=AlertDialog.Builder(this).setTitle("Очистить историю?").setNegativeButton("Отмена",null)
                    .setPositiveButton("Очистить") {_,_-> recent=emptyList(); library.store("recent",recent); lastStrip=""; render() }.show()
            }
        } else if(tab!=0) {
            if(subset!=null) chip(subset!!.title,true,R.drawable.ic_close) { setTab(1) }
            val active=f.genres.isNotEmpty() || f.minHeight>0 || f.onlineOnly
            val label=when(f.genres.size) {
                0 -> "Фильтры"
                1 -> Labels.category(f.genres.first())
                else -> "Жанры · "+f.genres.size
            }
            chip(label,active,R.drawable.ic_find) {picker().genres(::good)}
            if(active) {
                if(f.minHeight>0) chip("HD+",true) { filters=filters.copy(minHeight=0);render() }
                if(f.onlineOnly) chip("Есть сигнал",true,R.drawable.ic_signal) { signalDialog() }
                chip("Сбросить",false,R.drawable.ic_close) { filtersReset();render() }
            }
            if(tab==2) {
                chip("Сейчас",guideTime==0L) { guideTime=0;render() }
                val start=System.currentTimeMillis()/3600000L*3600000L
                val date=java.text.SimpleDateFormat("HH:mm",java.util.Locale.ROOT)
                for(i in 1..24) {
                    val t=start+i*3600000L
                    val name=date.format(java.util.Date(t))
                    chip(if(name=="00:00") "Завтра · 00:00" else name,t==guideTime) { guideTime=t;render() }
                }
            } else if(subset==null && !f.onlineOnly) {
                chip("Сигнал",false,R.drawable.ic_signal) {
                    if(filters.onlineOnly) signalDialog() else { filters=filters.copy(onlineOnly=true);render();checkGroup(false) }
                }
                if(!searching) chip("Только началось") { subset=Shelf.STARTED; render() }
            }
        }
        if(count.parent==null) options.place(count,WRAP,dp(44),left=5,right=5)
        optionStrip.post {
            if (previous >= 0 && !screen.full && !search.hasFocus() && !grid.hasFocus() && !navigation.hasFocus())
                options.getChildAt(previous.coerceAtMost(options.childCount - 2))?.requestFocus()
            else if (tab!=2 || guideTime==0L) optionStrip.scrollTo(0,0)
        }
    }

    private fun render(resetPosition:Boolean=true) {
        val f=filters
        val now=System.currentTimeMillis()
        if (guideTime in 1..now) guideTime=0L
        val atHome=tab==0 && !adultSection
        val selected=subset
        val scope=if(tab==3) {
            val ids=when {
                mine=="history" -> recent
                mine.startsWith("list:") -> library.ids(mine.drop(5))
                else -> (ordered + favorites).distinct().filter { it in favorites }
            }
            ids.mapNotNull { byId[it] }.filterNot { it.restricted }
        } else scope(f)
        val list=if(selected==null || adultSection) scope else byShelf(scope,selected,now)
        val shows=mutableMapOf<String,Show>()
        val rows=if(atHome) emptyList() else list.filter { c ->
            val show=when {
                adultSection -> null
                f.query.isNotEmpty() -> schedule.match(c.id,f.query,now) ?: schedule.current(c.id,now)
                tab==2 -> schedule.current(c.id,if(guideTime==0L) now else guideTime)
                selected!=null -> schedule.shelf(c,selected,now)
                else -> schedule.current(c.id,now)
            }
            if(show!=null) shows[c.id]=show
            (tab!=2 || show!=null) && (!f.onlineOnly || good(c)) &&
                (f.query.isEmpty() || matchesTerms(c.searchKey,f.query) || (show!=null && matchesTerms(show.key,f.query)))
        }
        adapter.channels=if(f.query.isEmpty()) rows else rows.sortedBy { c ->
            when {
                shows[c.id]?.let { it.onAir(now) && matchesTerms(it.key,f.query) }==true -> 0L
                matchesTerms(c.searchKey,f.query) -> 1L
                else -> shows[c.id]?.start ?: Long.MAX_VALUE
            }
        }
        adapter.guideMode=tab==2
        adapter.favorites=favorites
        adapter.shows=shows
        adapter.notifyDataSetChanged()
        if(resetPosition) grid.setSelection(0)
        if(atHome) {
            val shelves=linkedMapOf<Shelf,List<Channel>>()
            for(kind in Shelf.values()) {
                if(kind==Shelf.LOCAL && f.country.isBlank()) continue
                val section=byShelf(scope,kind,now)
                if (section.isNotEmpty()) shelves[kind]=section
            }
            homePage.bind(shelves,schedule,now,!useRail || screen.mini,resetPosition)
        }
        homePage.scroll.appear(atHome && scope.isNotEmpty())
        grid.appear(!atHome && rows.isNotEmpty())
        empty.appear(if(atHome) scope.isEmpty() else rows.isEmpty())
        empty.text=when {
            channels.isEmpty() -> "Открываем каталог…"
            tab==3 -> "Здесь пока пусто. Откройте каналы и нажмите на сердце или удерживайте OK."
            tab==2 && guideBusy -> "Загружаем телепрограмму…"
            tab==2 && !schedule.hasCurrent(now) -> "Программа недоступна. Нажмите для обновления."
            tab==2 && scope.none { it.id in schedule.shows } -> "Для выбранных каналов нет программы. Смените регион или фильтры."
            f.onlineOnly && health.running -> "Проверяем источники… "+health.completed+" / "+health.total
            f.onlineOnly -> "Нет подтверждённых эфиров. Нажмите для проверки."
            f.query.isNotBlank() && guideBusy -> "Загружаем программу для поиска…"
            searching -> "Совпадений нет. Измените запрос или закройте поиск."
            selected!=null -> "Передач пока нет. Нажмите, чтобы открыть каналы."
            else -> "Совпадений нет. Нажмите, чтобы снять фильтры и сохранить страну и регион."
        }
        val placeName = f.region.ifEmpty { Labels.country(f.country).ifBlank { "Все страны" } }
        location.text=if(adultSection) "18+" else if(!useRail && placeName.endsWith(" область"))
            placeName.removeSuffix(" область")+" обл." else placeName
        location.contentDescription="Мой регион · "+placeName
        lock.appear(adultSection)
        updateNav()
        updateStrip()
        updateCount()
        if (resetPosition) queueChecks()
    }

    private fun autoCheck() = runCatching {
        !(getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)

    private fun queueChecks() {
        main.removeCallbacks(checkVisible)
        if (active && !adultSection && !filters.onlineOnly) main.postDelayed(checkVisible, 650L)
    }

    private fun updateCount() {
        count.text = when {
            adultSection -> adapter.count.toString()
            health.running -> (if (resources.configuration.screenWidthDp <= 380) "Сеть  " else "Проверка  ") + health.completed + "/" + health.total
            guideBusy -> "Программа…"
            else -> adapter.count.toString() + "  канал" + when {
                adapter.count % 100 in 11..14 -> "ов"
                adapter.count % 10 == 1 -> ""
                adapter.count % 10 in 2..4 -> "а"
                else -> "ов"
            }
        }
    }

    private fun loadGuide(force: Boolean = false, network: Boolean = true) {
        val now = System.currentTimeMillis()
        if (channels.isEmpty() || adultSection || guideBusy ||
            !force && now - guideAttempt in 0 until (if (schedule.hasCurrent(now)) 3600000L else 180000L)) return
        val snapshot = channels
        if (network) guideAttempt = now
        guideBusy = true
        updateCount()
        epgWorker.execute {
            val result = runCatching { Guide.load(filesDir, snapshot, force, network) { assets.open("local-guide.bin") } }.getOrNull()
            main.post {
                if (isDestroyed) return@post
                guideBusy = false
                if (result != null && result.shows.isNotEmpty()) schedule = result
                if (!network && !schedule.hasCurrent(now) && (tab == 2 || searching)) loadGuide()
                screen.schedule = schedule
                if (!screen.full) render(false)
                if (force && active && !adultSection) {
                    val count = schedule.shows.count { (_, shows) -> shows.any { it.onAir(System.currentTimeMillis()) } }
                    message(if (count > 0) "Каналов с программой сейчас — " + count else "Нет свежей программы")
                }
            }
        }
    }

    private fun checkGroup(force: Boolean) {
        if (adultSection || screen.full) return
        val scope = filters.copy(onlineOnly = false)
        val now = System.currentTimeMillis()
        val group = channels.filter { c ->
            !c.restricted && scope.matches(c, false, favorites, if (scope.query.isBlank())
                schedule.current(c.id, now) else schedule.match(c.id, scope.query, now))
        }
        val candidates = group.filter { health.signal(it) == Signal.UNKNOWN }
        // Avoid blocking all workers behind one unavailable provider.
        val seen = hashSetOf<String>()
        val (distinct, rest) = (if (force) group else candidates).partition { c ->
            seen.add(c.sources.first().url.substringAfter("://").substringBefore('/'))
        }
        val targets = distinct + rest
        health.check(targets.take(36), force)
        if (targets.isEmpty() && filters.onlineOnly && !health.running) message("Проверка завершена")
    }

    private fun signalDialog() {
        dialog = AlertDialog.Builder(this).setTitle("Проверка сигнала")
            .setMessage("«Есть сигнал» означает, что для HLS получен фрагмент, для DASH — описание потока. «Проверено» — плеер уже показал кадр. Доступность может меняться.\n\n" +
                "В безлимитной сети проверяем видимые каналы автоматически. За один запуск проверяем до 36 каналов с учётом фильтров.")
            .setPositiveButton("Проверить ещё") { _, _ -> checkGroup(false) }
            .setNeutralButton("Заново") { _, _ -> checkGroup(true) }
            .setNegativeButton("Закрыть", null).show()
    }


    private fun openResult(position: Int) {
        val c = adapter.channels.getOrNull(position) ?: return
        if (tab == 2) programmes(c) else openChannel(c, adapter.channels, adapter.shows[c.id])
    }

    private fun date(show: Show): String =
        java.text.SimpleDateFormat("EEE, d MMM", java.util.Locale.forLanguageTag("ru")).format(java.util.Date(show.start)) + "   " + show.hours()

    private fun openChannel(c: Channel, list: List<Channel>, show: Show?) {
        if (c.restricted || show == null || show.start <= System.currentTimeMillis()) {
            if (show != null && show.end <= System.currentTimeMillis()) { render(false); programmes(c) }
            else if (!c.restricted && health.signal(c) == Signal.FAILED && c.sources.size == 1) {
                dialog = AlertDialog.Builder(this).setTitle(c.name)
                    .setMessage("Единственный источник недавно не ответил. Можно попробовать ещё раз или найти каналы с сигналом в этом жанре.")
                    .setPositiveButton("Повторить") { _, _ -> watch(c, list) }
                    .setNeutralButton("Похожие") { _, _ -> related(c) }
                    .setNegativeButton("Назад", null).show()
            } else watch(c, list)
            return
        }
        val reminder = Reminder(c.id, c.name, show)
        val enabled = Reminder.pending(this).any { it.key == reminder.key }
        val builder = AlertDialog.Builder(this).setTitle(show.title)
            .setMessage(c.name + "\n" + date(show) + "\n\n" +
                if (enabled) "Напоминание включено" else "Уведомим примерно за пять минут до начала.")
            .setNegativeButton("Назад", null)
            .setNeutralButton("В эфир") { _, _ -> watch(c, list) }
            .setPositiveButton(if (enabled) "Удалить" else "Напомнить") { _, _ ->
                if (enabled) {
                    reminder.set(this, false)
                    message("Напоминание удалено")
                } else enableReminder(reminder)
            }
        if (show.poster.isNotEmpty()) {
            val artwork = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                adjustViewBounds = true
                maxHeight = dp(160)
            }
            builder.setView(artwork)
            logos.poster(artwork, show.poster)
        }
        dialog = builder.show()
    }

    private fun programmes(c: Channel) {
        if (c.restricted || adultSection) return
        val now = System.currentTimeMillis()
        val shows = schedule.shows[c.id].orEmpty().filter { it.end > now && it.start <= now + 86400000L }
        if (shows.isEmpty()) loadGuide()
        val list = if (screen.full) playbackList else adapter.channels
        val alerts = Reminder.pending(this).filter { it.id == c.id }.map { it.show.start }.toSet()
        val items = shows.map { s ->
            (if (s.onAir(now)) "Сейчас   " + s.hours() else date(s)) +
                (if (s.start in alerts) "   • Напомнить" else "") + "\n" + s.title
        }
        val builder = AlertDialog.Builder(this).setTitle(c.name)
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("В эфир") { _, _ -> watch(c, list) }
        if (items.isEmpty()) builder.setMessage("Для канала пока нет программы на ближайшие сутки.")
        else builder.setItems(items.toTypedArray()) { _, i -> openChannel(c, list, shows[i]) }
        dialog = builder.show()
        val index = if (tab == 2 && guideTime > now) shows.indexOfFirst { it.onAir(guideTime) } else 0
        if (index > 0) dialog?.listView?.setSelection(index)
    }

    private fun reminders() {
        val list = Reminder.pending(this).filter { byId[it.id]?.restricted == false }
        if (list.isEmpty()) {
            message("Выберите будущую передачу в программе и нажмите «Напомнить»")
            return
        }
        choose("Напоминания", list.map { it.show.title + "\n" + it.name + "  ·  " + date(it.show) }) { index ->
            val item = list[index]
            byId[item.id]?.let { openChannel(it, listOf(it), item.show) }
        }
    }

    private fun enableReminder(item: Reminder) {
        if (adultSection || byId[item.id]?.restricted != false || item.show.start <= System.currentTimeMillis()) return
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            waiting = item
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 342)
            return
        }
        if (!Reminder.channel(this)) { message("Включите уведомления в настройках Android"); return }
        item.set(this, true)
        message("Напоминание добавлено")
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 342) return
        val item = waiting ?: return
        waiting = null
        if (results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) enableReminder(item)
        else message("Без разрешения напоминание не сработает")
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        launchId = intent.getStringExtra("channel")
        launchChannel()
    }

    private fun launchChannel() {
        val id = launchId ?: return
        if (!active || channels.isEmpty()) return
        launchId = null
        intent.removeExtra("channel")
        if (adultSection) return
        val c = byId[id]?.takeUnless { it.restricted } ?: return
        dialog?.dismiss()
        watch(c, listOf(c))
    }

    private fun menu(c: Channel) {
        if (c.restricted) { watch(c, adapter.channels); return }
        val choices = linkedMapOf<String, () -> Unit>()
        choices["Смотреть"] = { watch(c, adapter.channels) }
        choices["Программа канала"] = { programmes(c) }
        choices[if (c.id in favorites) "Убрать из избранного" else "В избранное"] = { toggleFavorite(c) }
        choices["В подборку…"] = { collections(c) }
        if (tab == 3 && mine != "history") {
            val name = mine.removePrefix("list:")
            val ids = if (mine.isEmpty()) (ordered + favorites).distinct().filter { it in favorites } else library.ids(name)
            val index = ids.indexOf(c.id)
            fun replace(values: List<String>) {
                if (mine.isEmpty()) { ordered = values; library.store("order", values) }
                else library.save(name, values)
                render(false)
                grid.setSelection(adapter.channels.indexOfFirst { it.id == c.id }.coerceAtLeast(0))
            }
            if (index > 0) choices["Переместить выше"] = { replace(orderedIds(ids, c.id, index - 1)) }
            if (index >= 0 && index < ids.lastIndex) choices["Переместить ниже"] = { replace(orderedIds(ids, c.id, index + 1)) }
            if (mine.isNotEmpty()) choices["Убрать из подборки"] = { replace(ids - c.id) }
        }
        choose(c.name, choices.keys.toList()) { choices.values.elementAt(it).invoke() }
    }

    private fun collections(c: Channel?) {
        if (adultSection || c?.restricted == true) return
        val names = library.names()
        fun select(name: String) {
            val ids = library.ids(name)
            if (c == null) {
                library.save(name, ids)
                mine = "list:" + name
            } else {
                val remove = c.id in ids
                library.save(name, if (remove) ids - c.id else ids + c.id)
                message(if (remove) "Убрано из подборки «$name»" else "Добавлено в «$name»")
            }
            render(c == null)
        }
        val labels = names.map { name ->
            val ids = library.ids(name)
            (if (c != null && c.id in ids) "✓  " else "") + name + "   ·   " + ids.size
        }
        choose(if (c == null) "Мои подборки" else "Добавить или убрать", listOf("＋  Новая подборка") + labels) { index ->
            if (index > 0) select(names[index-1])
            else {
                val field = input("Название подборки") {}.apply {
                    filters = arrayOf(android.text.InputFilter.LengthFilter(32))
                    imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                }
                val box = AlertDialog.Builder(this).setTitle("Новая подборка").setView(field)
                    .setPositiveButton("Создать", null).setNegativeButton("Отмена", null).show()
                dialog = box
                val ok = box.getButton(AlertDialog.BUTTON_POSITIVE)
                ok.setOnClickListener {
                    val value = field.text.toString().trim()
                    if (value.isBlank()) field.error = "Введите название"
                    else if (names.any { it.equals(value, true) }) field.error = "Такая подборка уже есть"
                    else { box.dismiss(); select(value) }
                }
                field.setOnEditorActionListener { _, _, _ -> ok.performClick(); true }
                field.requestFocus()
            }
        }
    }

    private fun deleteList() {
        val name = mine.removePrefix("list:")
        dialog = AlertDialog.Builder(this).setTitle("Удалить подборку «$name»?")
            .setNegativeButton("Нет", null).setPositiveButton("Удалить") { _, _ ->
                library.delete(name)
                mine = ""
                render()
            }.show()
    }

    private fun record(c: Channel) {
        if (c.restricted || adultSection) return
        recent = orderedIds(recent, c.id, 0).take(30)
        library.store("recent", recent)
    }

    private fun toggleFavorite(c: Channel) {
        if (c.restricted && !adultSection) return
        ordered = (ordered + favorites).distinct().filter { it in favorites }
        favorites = if (c.id in favorites) favorites - c.id else favorites + c.id
        ordered = if (c.id in favorites) ordered + c.id else ordered - c.id
        prefs.edit().putStringSet("favorites", favorites).apply()
        library.store("order", ordered)
        if (screen.visible && screen.player.channel?.id == c.id) screen.liked(c.id in favorites)
        if (!screen.full) render(false)
    }

    private fun watch(c: Channel, list: List<Channel>) {
        if (c.restricted != adultSection) return
        keyboard(false)
        fun open() {
            if (!active || adultSection != c.restricted || byId[c.id]?.restricted != c.restricted) return
            playbackList = list.filter { it.restricted == adultSection }.takeIf { c in it } ?: listOf(c)
            if (screen.mini) { screen.compact(false); reserveMini() }
            home.appear(false)
            screen.play(c, c.id in favorites)
        }
        if (!c.restricted) open() else {
            if (screen.visible) backToGrid()
            val hash = prefs.getString("hash", null) ?: return
            enterPin(null, hash, "Открыть канал 18+") { open() }
        }
    }

    private fun similar() {
        val c = screen.player.channel ?: return
        if (adultSection || c.restricted) return
        related(c)
    }

    private fun related(c: Channel) {
        if (screen.visible) backToGrid()
        if (searching) hideSearch()
        filters = Filters(country = c.country, genres = c.genres.toSet(), onlineOnly = true)
        setTab(1)
        checkGroup(false)
    }

    private fun zap(direction: Int) {
        val list = if (filters.onlineOnly && !adultSection && tab == 1 && !searching && subset == null &&
            playbackList.size < 2) {
            (playbackList + scope(filters).filter(::good)).distinctBy { it.id }
        } else playbackList
        if (list.size < 2) {
            message("В этом списке один канал")
            return
        }
        val current = list.indexOfFirst { it.id == screen.player.channel?.id }
        watch(list[(current + direction + list.size) % list.size], list)
    }

    private fun backToGrid() {
        val id = screen.player.channel?.id
        val mini = screen.mini
        screen.hide()
        home.appear(true)
        reserveMini()
        pending?.let { channels = it; byId = it.associateBy { c -> c.id }; pending = null }
        render(false)
        if (active && (!mini || tv)) {
            focusContent()
            if (tab != 0 && !mini) grid.setSelection(adapter.channels.indexOfFirst { it.id == id }.coerceAtLeast(0))
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (screen.full) screen.touch(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (screen.full && screen.key(event)) return true
        if (tv && !screen.full && event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && screen.mini && grid.hasFocus()) {
                return screen.focusMini()
            }
            if (navigation.visibility == View.VISIBLE && !navigation.hasFocus() &&
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                val firstColumn = grid.hasFocus() && grid.selectedItemPosition % grid.numColumns.coerceAtLeast(1) == 0
                val atEdge = currentFocus == homePage.first || currentFocus == location ||
                    currentFocus == empty || currentFocus == options.getChildAt(0)
                if (atEdge || firstColumn) return sections[tab].requestFocus()
            }
        }
        if (!screen.full && !adultSection && event.keyCode == KeyEvent.KEYCODE_SEARCH) {
            if (event.action == KeyEvent.ACTION_DOWN && !searching) showSearch(true)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Legacy Android TV navigation")
    override fun onBackPressed() {
        when {
            screen.full -> backToGrid()
            searching -> showSearch(false)
            adultSection -> relock()
            screen.mini -> backToGrid()
            subset != null -> setTab(1)
            tab != 0 -> setTab(0)
            else -> finish()
        }
    }

    private fun choose(label: String, entries: List<String>, current: Int = -1, select: (Int) -> Unit) {
        val builder = AlertDialog.Builder(this).setTitle(label).setNegativeButton("Отмена", null)
        if (current >= 0) builder.setSingleChoiceItems(entries.toTypedArray(), current) { d, i ->
            d.dismiss()
            select(i)
        } else builder.setItems(entries.toTypedArray()) { _, i -> select(i) }
        dialog = builder.show()
    }

    private fun settings() {
        var taps = 0
        val entries = arrayOf("Качество видео", if (refreshing) "Обновление…" else "Обновить каталог",
            "Проверить сигнал", "Обновить программу", "Управление и источники",
            "Эфирно ${BuildConfig.VERSION_NAME}   ·   Сборка ${BuildConfig.VERSION_CODE}")
        val options = line(true).apply { padding(12, 0) }
        val picker = AlertDialog.Builder(this).setTitle("Настройки").setNegativeButton("Закрыть", null)
            .setView(ScrollView(this).apply { addView(options) }).create()
        fun select(pos: Int) {
            if (pos == 5) {
                taps++
                if (taps < 5) return
            }
            picker.dismiss()
            when (pos) {
                0 -> quality()
                1 -> refresh(true)
                2 -> signalDialog()
                3 -> loadGuide(true)
                4 -> dialog = AlertDialog.Builder(this).setTitle("Эфирно  ·  ${BuildConfig.VERSION_NAME}")
                    .setMessage("OK — открыть канал. Удерживайте OK, чтобы открыть меню канала. " +
                        "В плеере стрелки вверх и вниз переключают каналы при скрытой панели. OK показывает кнопки.\n\n" +
                        "Поиск по каналам и передачам на ближайшие сутки. В «Программе» выберите время и канал, чтобы включить напоминание. Смахните видео влево или вправо для смены канала.\n\nИсточники — iptv-org, Free-TV, Nexonic, EPG.today и Open-EPG. Доступность, качество и реклама в эфире зависят от вещателя. " +
                        "Часть каналов работает только в отдельных странах или по расписанию.")
                    .setPositiveButton("Закрыть", null).show()
                5 -> parental()
            }
        }
        entries.forEachIndexed { index, label ->
            val option = action(label) { select(index) }.apply {
                gravity = Gravity.CENTER_VERTICAL
                background = states(0, 12)
                textSize = if (index == 5) 14f else 16f
                if (index == 5) setTextColor(muted)
                val symbol = getDrawable(listOf(R.drawable.ic_signal, R.drawable.ic_tune,
                    R.drawable.ic_signal, R.drawable.ic_search, R.drawable.ic_globe, R.drawable.ic_owl)[index])!!.mutate()
                symbol.setTint(if (index == 5) muted else mint)
                symbol.setBounds(0, 0, dp(20), dp(20))
                setCompoundDrawables(symbol, null, null, null)
                compoundDrawablePadding = dp(14)
            }
            options.place(option, MATCH, dp(50))
        }
        dialog = picker
        picker.show()
        options.getChildAt(0).requestFocus()
    }

    private fun quality() {
        val caps = listOf(0, 1080, 720, 480)
        choose("Качество видео", listOf("Авто · по скорости сети", "До 1080p", "До 720p", "До 480p"),
            caps.indexOf(screen.player.limit)) {
            screen.player.limit = caps[it]
            prefs.edit().putInt("limit", caps[it]).apply()
            screen.updateButtons()
        }
    }

    private fun chooseSource() {
        val c = screen.player.channel ?: return
        choose("Источник эфира", c.sources.map {
            it.quality + "  ·  " + URI(it.url).host + (if (it.geo) "  ·  Гео" else "") +
                (if (it.intermittent) "  ·  По расписанию" else "")
        }, screen.player.index) { index ->
            if (screen.visible && (!c.restricted || adultSection)) screen.play(c, c.id in favorites, index)
        }
    }

    private fun message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    private fun parental() {
        val saved = prefs.getString("hash", null)
        if (saved == null) {
            dialog = AlertDialog.Builder(this).setTitle("Доступ для взрослых")
                .setMessage("Только для совершеннолетних. Задайте PIN из 4–8 цифр. Код потребуется перед каждым открытием канала 18+.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Задать PIN") { _, _ ->
                    enterPin(null, null) { parental() }
                }.show()
            return
        }
        choose("Доступ для взрослых", listOf(
            if (adultSection) "Закрыть раздел 18+" else "Открыть каналы 18+", "Изменить PIN")) {
            if (it == 1) {
                enterPin(null, saved, "Текущий PIN") {
                    enterPin(null, null) { message("PIN изменён") }
                }
            } else if (adultSection) relock() else {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (screen.visible) backToGrid()
                tab = 1
                subset = null
                adultSection = true
                lock.visibility = View.VISIBLE
                filters = Filters(country = "")
                render()
                grid.requestFocus()
            }
        }
    }

    private fun enterPin(first: String?, saved: String?, reason: String = "", success: () -> Unit) {
        if (prefs.getLong("blocked", 0) > System.currentTimeMillis()) {
            message("Попробуйте снова через минуту")
            return
        }
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(android.text.InputFilter.LengthFilter(8))
            gravity = Gravity.CENTER
            isSaveEnabled = false
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val label = when {
            saved != null -> reason + " · PIN"
            first != null -> "Повторите PIN"
            else -> "Новый PIN · 4–8 цифр"
        }
        val prompt = AlertDialog.Builder(this).setTitle(label).setView(field)
            .setNegativeButton("Отмена", null).setPositiveButton("Далее", null).create()
        prompt.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        prompt.show()
        dialog = prompt
        val ok = prompt.getButton(AlertDialog.BUTTON_POSITIVE)
        field.setOnEditorActionListener { _, _, _ -> ok.performClick(); true }
        ok.setOnClickListener {
            if (!ok.isEnabled) return@setOnClickListener
            val pin = field.text.toString()
            if (!Pin.valid(pin)) { field.error = "Нужно 4–8 цифр"; return@setOnClickListener }
            if (saved == null && first == null) {
                prompt.dismiss()
                enterPin(pin, null, success = success)
                return@setOnClickListener
            }
            if (first != null && pin != first) { field.error = "PIN не совпадает"; return@setOnClickListener }
            ok.isEnabled = false
            val token = session
            Thread {
                val newHash = if (saved == null) Base64.encodeToString(Pin.create(pin), Base64.NO_WRAP) else null
                val correct = saved == null || Pin.verify(pin, Base64.decode(saved, Base64.NO_WRAP))
                main.post {
                    if (token != session || !active || !prompt.isShowing) return@post
                    prompt.dismiss()
                    if (correct) {
                        prefs.edit().putString("hash", newHash ?: saved).remove("tries").remove("blocked").apply()
                        success()
                    } else {
                        val tries = prefs.getInt("tries", 0) + 1
                        val edit = prefs.edit().putInt("tries", tries % 5)
                        if (tries >= 5) edit.putLong("blocked", System.currentTimeMillis() + 60000L)
                        edit.apply()
                        message("Неверный PIN")
                    }
                }
            }.start()
        }
        field.requestFocus()
    }

    private fun relock() {
        if (!adultSection) return
        tab = 0
        adultSection = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        lock.visibility = View.GONE
        filters = savedFilters()
        if (toolbar.visibility != View.VISIBLE) showSearch(false)
        render()
    }

    override fun onStart() {
        super.onStart()
        active = true
        launchChannel()
        main.postDelayed(tick, 30000L)
        if (channels.isNotEmpty()) { render(false); queueChecks() }
        if (!adultSection) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun onStop() {
        active = false
        main.removeCallbacks(tick)
        main.removeCallbacks(checkVisible)
        session++
        dialog?.dismiss()
        if (screen.visible) backToGrid()
        relock()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        epgWorker.shutdownNow()
        logos.close()
        health.close()
        screen.player.close()
        super.onDestroy()
    }
}

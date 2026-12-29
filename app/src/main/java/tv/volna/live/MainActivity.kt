package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import java.util.concurrent.Executors

@UnstableApi
class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("volna", MODE_PRIVATE) }
    private val repository by lazy { Repository(applicationContext) }
    private val logos by lazy { Logos(this) }
    private val health = StreamHealth {
        if (::grid.isInitialized && active && !isPlayingFull && !isDestroyed && programmeSheet == null && preferencesPanel?.isShowing != true) {
            if (filters.onlineOnly && tab != 0) render(false) else {
                adapter.refreshVisible(grid)
                updateCount()
            }
        }
    }
    private val tv get() = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
        Configuration.UI_MODE_TYPE_TELEVISION || intent.hasCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER)
    private var filters = Filters()
    private var favorites = setOf<String>()
    private var catalog = ChannelIndex(emptyList())
    private val channels get() = catalog.rows
    private val countries get() = catalog.countries
    private val byId get() = catalog.byId
    private var worldReturnTag: String? = null
    private var adultSection = false
    private val refreshing get() = settingsState.catalogueBusy
    private var active = false
    private var session = 0
    private var pending: ChannelIndex? = null
    private var dialog: AlertDialog? = null
    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private lateinit var grid: GridView
    private lateinit var cardDetails: TextView
    private lateinit var adapter: ChannelGrid
    private lateinit var count: TextView

    private lateinit var content: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var navigation: LinearLayout
    private lateinit var sections: List<TextView>
    private lateinit var topSettings: View
    private lateinit var location: TextView
    private lateinit var channelPanel: ChannelPanel
    private lateinit var find: LinearLayout
    private lateinit var optionStrip: HorizontalScrollView
    private lateinit var options: LinearLayout
    private lateinit var homePage: HomePage
    private lateinit var empty: TextView
    private lateinit var lock: ImageView
    private lateinit var search: EditText
    private lateinit var toolbar: LinearLayout
    private val reception by lazy { Reception(this) }
    private var playbackScreen: WatchScreen? = null
    private val isPlayingFull get() = playbackScreen?.full == true
    private val playerVisible get() = playbackScreen?.visible == true
    private val miniVisible get() = playbackScreen?.mini == true
    // The catalogue, guide and search don't need a video surface or subtitle controls.
    private val screen: WatchScreen get() = playbackScreen ?: WatchScreen(
        this, root, logos, health, ::backToGrid, ::zap, ::toggleFavorite, ::chooseSource,
        ::quality, ::similar, ::toggleMini, ::record, ::programmes, ::captions, ::skipFailedTour, reception, tv
    ).also {
        playbackScreen = it
        it.player.limit = prefs.getInt("limit", 0)
        it.miniGuide = { timeline(true) }
        it.schedule = schedule
    }
    private val epgWorker = Executors.newSingleThreadExecutor()
    private var schedule = Schedule()
    private var preferencesPanel: SettingsPanel? = null
    private var confirmedOnly = false
    private val translation by lazy { GuideTranslation(this) {
        if (!isDestroyed && active && !adultSection) {
            if (!isPlayingFull && programmeSheet == null && preferencesPanel?.isShowing != true) {
                // A translation changes the bound Show. Only rebuild lists that depend on the title.
                if (tab == 0 || filters.query.isNotEmpty() || subset != null) render(false)
                else {
                    adapter.refreshVisible(grid,titles = true)
                    updateNextOnTv()
                }
            }
            if (playerVisible) screen.refreshInfo()
            programmeSheet?.refresh(schedule,guideBusy)
            preferencesPanel?.refreshGuide(onlyIssue = true)
        }
    } }
    private var programmeSheet: ProgrammeSheet? = null
    private var lastTranslation = 0L
    private fun translateGuide(priority: String? = null) {
        lastTranslation = System.currentTimeMillis()
        val regions = schedule.shows.keys.mapNotNull { id ->
            byId[id]?.takeUnless { it.restricted }?.let { id to it.country }
        }.toMap()
        translation.apply(schedule,guideCountry(),regions,priority ?: programmeSheet?.channelId ?: playbackScreen?.player?.channel?.id,
            if (tab == 2 && !isPlayingFull) guideTime else 0L)
    }
    private var guideBusy = false
    private val guideAttempt = mutableMapOf<String,Long>()
    private var importedGuide=Schedule()
    private val guides = linkedMapOf<String,Schedule>()
    private var pendingGuide = false
    private var pendingForce = false
    private var pendingCountry: String? = null
    private fun guideCountry() = if (isPlayingFull && !adultSection)
        screen.player.channel?.country ?: filters.country.ifBlank { "RU" } else filters.country.ifBlank { "RU" }
    private val watchGuide = Runnable {
        val channel = playbackScreen?.player?.channel
        if (active && playerVisible && !adultSection && channel != null && !channel.restricted) {
            loadGuide(network=autoCheck(),country=channel.country)
            if (channel.id in schedule.shows) translateGuide(channel.id)
        }
    }
    private var tab = 0
    private var guideTime = 0L
    private var subset: Shelf? = null
    private var mine = ""
    private var playbackList = emptyList<Channel>()
    private val library by lazy { Library(prefs) }
    private var recent = emptyList<String>()
    private var ordered = emptyList<String>()
    private var lastStrip = ""
    private var tour: WorldTour? = null
    private var tourSkips = 0
    private var tourPosition = 0
    private var tourOffset = 0
    private var returnTab = 0
    private var waiting: Reminder? = null
    private var launchId: String? = null
    private var expanded = false
    private val searching get() = find.visibility == View.VISIBLE
    private val useRail get() = tv || resources.configuration.screenWidthDp >= 720 ||
        (resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp < 480)
    private val pad get() = catalogPadding(tv)
    private val cardSize get() = CardSize.saved(prefs.getString(CardSize.KEY,null))
    private val automaticSignal get() = prefs.getBoolean("probe.visible",false)

    private fun visibleGrid() = visibleChannels(adapter.channels,grid.firstVisiblePosition,grid.lastVisiblePosition)

    private val checkVisible = Runnable {
        if (active && hasWindowFocus() && !adultSection && !playerVisible && !filters.onlineOnly && preferencesPanel?.isShowing != true &&
            dialog?.isShowing != true && programmeSheet == null && activeTimeline?.isShowing != true && !health.running) {
            val visible = if (tab == 0) homePage.visibleChannels() else visibleGrid()
            val group = automaticChecks(visible,automaticSignal,autoCheck(),if (Performance.light) 4 else 12) {
                health.signal(it) == Signal.UNKNOWN
            }
            if (group.isNotEmpty()) {
                checkingAutomatically = true
                health.check(group,secureOnly=true) {
                    checkingAutomatically = false
                    queueChecks()
                }
            }
        }
    }

    private var checkingAutomatically = false
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private var lastUnmetered = false
    private val refreshConnection = Runnable {
        if (active && !isDestroyed) {
            val allowed = autoCheck()
            if (allowed != lastUnmetered) {
                lastUnmetered = allowed
                reception.updateNetwork()
                if (automaticSignal) probePreferenceChanged()
            }
        }
    }
    private val networkEvents = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            main.post(refreshConnection)
        }
        override fun onLost(network: Network) { main.post(refreshConnection) }
    }

    internal fun probePreferenceChanged() {
        main.removeCallbacks(checkVisible)
        if (checkingAutomatically && (!automaticSignal || !autoCheck())) {
            checkingAutomatically = false
            health.stopChecks()
        } else queueChecks()
        updateStrip()
        updateCount()
        adapter.refreshVisible(grid)
    }
    private val tick = object: Runnable {
        override fun run() {
            if (playerVisible) screen.refreshInfo()
            programmeSheet?.refresh(schedule,guideBusy)
            preferencesPanel?.refreshGuide()
            if (!isPlayingFull && programmeSheet == null && preferencesPanel?.isShowing != true) render(false)
            if (translation.target.isNotEmpty() && schedule.shows.isNotEmpty() && !adultSection && !guideBusy &&
                System.currentTimeMillis() - lastTranslation >= 60000L) translateGuide()
            if (!adultSection && autoCheck()) {
                queueChecks()
                loadGuide()
                if (!refreshing && channels.isNotEmpty() && repository.due() && !isPlayingFull) refresh(false)
            }
            main.postDelayed(this,30000)
        }
    }

    private fun deviceList(base:List<Channel>,now:Long):List<Channel> {
        return base.filter { !it.restricted && reception.confirmed(it,now) }
            .sortedByDescending { reception.record(it)?.time }
    }

    private fun mergeSchedules() {
        schedule=Schedule(buildMap {
            guides.values.forEach { putAll(it.shows) }
            putAll(importedGuide.shows)
        })
        playbackScreen?.schedule=schedule
    }

    private var fileRevision=0
    private fun readPersonalGuide(rows:List<Channel>) {
        val token=++fileRevision
        importedGuide=Schedule()
        mergeSchedules()
        if (!catalog.hasPersonal) return
        epgWorker.execute {
            val result=repository.personal.schedule(rows)
            main.post {
                if (isDestroyed || token!=fileRevision) return@post
                importedGuide=result
                mergeSchedules()
                if (!isPlayingFull) render(false)
                if (playerVisible) screen.refreshInfo()
                programmeSheet?.refresh(schedule,guideBusy)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pickFile(guide:Boolean) {
        try {
            startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*"),if(guide) 347 else 346)
        } catch (_:Exception) { message(tr("Нет приложения для выбора файлов","No file picker installed")) }
    }

    private fun importFile(uri:android.net.Uri?,guide:Boolean) {
        if (adultSection || playerVisible) { message(tr("Сначала закройте эфир","Close the player first"));return }
        if (uri!=null && uri.scheme!="content") return
        val snapshot=channels
        message(tr("Обработка…","Processing…"))
        worker.execute {
            val result=runCatching {
                val count=if(uri==null) { repository.personal.clear();0 }
                else requireNotNull(contentResolver.openInputStream(uri)).use { repository.personal.install(it,guide,snapshot) }
                count to ChannelIndex(repository.load())
            }
            main.post {
                if(isDestroyed || adultSection) return@post
                result.onSuccess { (count,rows) ->
                    pending=null
                    applyChannels(rows)
                    mine=if (uri==null) "" else "personal"
                    setTab(3)
                    message(if (uri==null) tr("Список удалён","List removed") else
                        (if (guide) tr("Каналов с программой · ","Channels with listings · ") else tr("Каналов · ","Channels · "))+count)
                }.onFailure { message(tr("Проверьте формат, размер файла и совпадение tvg-id с актуальным расписанием.",
                    "Check file size, format and matching tvg-id values in current listings.")) }
            }
        }
    }

    private fun tvHealth() {
        val r=reception
        r.updateNetwork()
        val now=System.currentTimeMillis()
        val items=channels.filter { !it.restricted && it.id in favorites }
        val stats=items.mapNotNull { r.record(it) }.filter { it.confirmed(now) }
        val failures=items.count { health.signal(it)==Signal.FAILED || r.record(it)?.let { p -> p.lastFailure>=p.time && now-p.lastFailure in 0..900000 }==true }
        val last=if(repository.lastCheck==0L) tr("Встроенный каталог","Bundled catalogue") else
            java.text.SimpleDateFormat("dd MMM HH:mm",Lang.locale).format(java.util.Date(repository.lastCheck))
        val message=listOf(r.networkLabel()+"   ·   "+last,
            tr("Каналов в избранном","Favourites")+"   "+items.size,
            tr("Стабильный просмотр за неделю","Stable playback this week")+"   "+stats.size,
            tr("Недавние сбои","Recent issues")+"   "+failures,
            tr("Без истории воспроизведения","No playback history")+"   "+items.count { r.record(it)==null },
            tr("Средний старт","Average startup")+"   "+(if (stats.isEmpty()) "—" else stats.map { it.delay }.average().toInt().toString()+tr(" мс"," ms")),
            tr("Среднее разрешение","Average height")+"   "+(if (stats.none { it.height>0 }) "—" else stats.filter { it.height>0 }.map { it.height }.average().toInt().toString()+"p")
        ).joinToString("\n\n")
        dialog=AlertDialog.Builder(this).setTitle(tr("Статистика избранных каналов","Favourite channel statistics")).setMessage(message)
            .setPositiveButton(tr("Проверить","Check")) {_,_-> preferencesPanel?.dismiss();checkMenu() }
            .setNeutralButton(tr("Обновить","Refresh")) {_,_-> refresh(true) }.setNegativeButton("OK",null).show()
    }

    private fun checkMenu() {
        if (adultSection || playerVisible) { message(tr("Сначала закройте эфир","Close the player first"));return }
        val options=listOf(tr("Избранное","Favourites"),tr("Страна и фильтры","Country and filters"),
            tr("Личный плейлист","Personal playlist"),tr("Выбрать жанр","Choose genre"))
        fun ask(rows:List<Channel>) {
            if(rows.isEmpty()) { message(tr("Нет каналов в этой группе","No channels in this group"));return }
            choose(tr("Каналов · ","Channels · ")+rows.size,listOf(
                tr("Сигнал · без плеера","Signal · no player"),
                tr("Показать первый кадр · расходует трафик","Decode first frame · uses data"))) { index ->
                if (!adultSection && !playerVisible)
                    dialog=checkChannels(rows,index==1,health,reception) { if (active && !isDestroyed) render(false) }
            }
        }
        choose(tr("Проверить мои каналы","Check my channels"),options) { i ->
            when(i) {
                0 -> ask(channels.filter { it.id in favorites && !it.restricted })
                1 -> ask(scope(filters))
                2 -> ask(channels.filter { it.id.startsWith(PERSONAL) && !it.restricted })
                else -> {
                    val base=scope(filters.copy(genres=emptySet(),category=""))
                    val genres=base.flatMap { it.genres }.distinct().sortedBy(Labels::category)
                    choose(tr("Жанр","Genre"),genres.map(Labels::category)) { j -> ask(base.filter { genres[j] in it.genres }) }
                }
            }
        }
    }

    private fun savedFilters() = Filters(country = prefs.getString("country","RU").orEmpty(),
        region = prefs.getString("region","").orEmpty(), zone=prefs.getString("zone","").orEmpty(),
        national = prefs.getBoolean("national",false))

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(Lang.configure(base))
    }

    override fun onCreate(state: Bundle?) {
        Appearance.applyTo(this)
        super.onCreate(state)
        Performance.configure(this)
        // Start reading while Android builds the first window. Results post back after onCreate.
        worker.execute {
            val result = runCatching { ChannelIndex(repository.load()) }
            main.post {
                if (isDestroyed) return@post
                result.onSuccess {
                    applyChannels(it)
                    if (repository.due()) refresh(false)
                }.onFailure {
                    android.util.Log.e("Volna", "Catalogue load failed", it)
                    empty.text = tr("Не удалось открыть список. Обновите каталог в настройках.", "Could not open the list. Refresh the catalogue in Settings.")
                    refresh(true)
                }
            }
        }
        settingsState.release = Updates.cached(prefs)
        releaseWorker.execute { Updates.clean(applicationContext) }
        favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        filters = savedFilters()
        recent=library.read("recent")
        ordered=library.read("order")
        launchId=intent.getStringExtra("channel")
        if (state==null && launchId==null && prefs.getBoolean("simple",false)) launchId=recent.firstOrNull()
        root = FrameLayout(this)
        home = line(true)
        root.addView(home, MATCH, MATCH)
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            home.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            root.post { reserveMini() }
            insets
        }
        buildHome()
        epgWorker.execute { homePage.prepareArtwork() }
        empty.text = tr("Открываем каталог…", "Opening channels…")
        channelView=prefs.getInt("channelView",0).coerceIn(0,if(Performance.light) 1 else 2)
        Languages.shared.ready = {
            if (!isDestroyed) {
                if (translation.target.isNotEmpty()) translateGuide()
                playbackScreen?.player?.captions?.let { if (it.target.isNotEmpty()) it.refreshTranslation() }
            }
        }
        logos.trim()
        home.setBackgroundColor(ink)
        adapter.reception = reception
        setContentView(root)
        resize()
        render()
    }

    private fun buildHome() {
        channelPanel=ChannelPanel(this,tv,prefs,{ picker().location() },{ showSearch(true) },
            ::channelAction,::moreChannelActions).apply { appear(false) }
        toolbar=line().apply {padding(0,3)}
        val compactHeader = !tv && resources.configuration.screenWidthDp < 360
        toolbar.place(efirnoLogo(),dp(if (compactHeader) 92 else 115),dp(48),right=4)
        location=action("") { picker().location() }.apply {
            textSize=13f; padding(6,0);setTextColor(mint)
            gravity=Gravity.CENTER_VERTICAL
            symbol(R.drawable.ic_pin,mint,16)
            compoundDrawablePadding=dp(4)
            background=states(0)
        }
        if (tv) {
            location.maxWidth = dp(260)
            toolbar.place(location, WRAP, dp(48))
            toolbar.place(Space(this), 0, dp(48), 1f)
        } else {
            toolbar.place(location,0,dp(48),1f)
            toolbar.place(channelPanel.location.apply { appear(false) },0,dp(48),1f)
        }
        if(tv) toolbar.place(TextClock(this).apply {
            setTextColor(muted);textSize=16f;format12Hour="HH:mm";format24Hour="HH:mm"
        },right=12)
        lock=icon(R.drawable.ic_lock,tr("Закрыть раздел", "Lock section"),deep,mint) { relock() }.apply { appear(false) }
        toolbar.place(lock,dp(44),dp(44))
        toolbar.place(icon(R.drawable.ic_search,tr("Поиск", "Search"),0) { showSearch(true) },dp(46),dp(46))
        topSettings=icon(R.drawable.ic_tune,tr("Настройки", "Settings"),0) { settings() }
        toolbar.place(topSettings,dp(46),dp(46))

        search=input(tr("Канал, фильм или сериал", "Channel, film or series")) {
            filters=filters.copy(query=searchTerms(it))
            render()
        }.apply {
            setOnFocusChangeListener { _, _ -> if (::find.isInitialized && searching) updateStrip() }
            setOnEditorActionListener { _,_,_ ->
                keyboard(false)
                if(adapter.count>0) grid.requestFocus() else empty.requestFocus()
                true
            }
        }
        find=line().apply {
            visibility=View.GONE
            padding(0,5)
            place(search,0,dp(48),1f)
            if(!tv || packageManager.hasSystemFeature("android.hardware.microphone"))
                place(icon(R.drawable.ic_mic,tr("Голосовой поиск", "Voice search"),0,mint) { voice() },dp(46),dp(46))
            place(icon(R.drawable.ic_close,tr("Закрыть поиск", "Close search"),0) { showSearch(false) },dp(46),dp(46))
        }
        sections=listOf(tr("Главная", "Home"),tr("Каналы", "Channels"),tr("Программа", "Guide"),tr("Моё", "My TV"),tr("Настройки","Settings")).mapIndexed { i,name ->
            action(name) {
                if (i == 4) settings() else {
                    if (searching) hideSearch()
                    setTab(i)
                }
            }.apply {
                setOnKeyListener { _,code,event ->
                    if(tv && code==KeyEvent.KEYCODE_DPAD_RIGHT && event.action==KeyEvent.ACTION_DOWN) {
                        if(tab!=i) performClick()
                        if(i!=4) focusContent()
                        true
                    } else false
                }
            }
        }
        navigation=line()
        options=line()
        optionStrip=rail(options)
        count=text("",12,muted,true).apply { gravity=Gravity.CENTER_VERTICAL; }
        adapter=ChannelGrid(this,logos,health,::toggleFavorite,::menu,tv)
        grid = GridView(this).apply {
            adapter = this@MainActivity.adapter
            setPadding(0, dp(2), 0, dp(20))
            clipToPadding = false
            verticalSpacing = dp(if (tv) 7 else 9)
            horizontalSpacing = dp(GRID_GAP)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            setOnItemClickListener { _, _, pos, _ -> openResult(pos) }
            onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent:AdapterView<*>?,v:View?,pos:Int,id:Long) {
                    updateNextOnTv()
                    if (channelView==2 && hasFocus()) this@MainActivity.adapter.channels.getOrNull(pos)?.let { preview(it,false) }
                }
                override fun onNothingSelected(parent:AdapterView<*>?) {
                    channelPanel.next.text = ""
                    cardDetails.text = ""
                    cancelPreview(false)
                }
            }
            setOnFocusChangeListener { _,focused ->
                updateNextOnTv()
                if (focused && channelView==2) this@MainActivity.adapter.channels.getOrNull(selectedItemPosition)?.let { preview(it,false) }
                else cancelPreview(false)
            }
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
                    tab==2 && guides[guideCountry()]?.hasCurrent(System.currentTimeMillis()) != true -> loadGuide(true)
                    confirmedOnly && tab == 1 && !adultSection -> { confirmedOnly = false; render() }
                    this@MainActivity.filters.onlineOnly -> checkGroup(true)
                    searching -> showSearch(false)
                    tab==3 -> setTab(1)
                    subset!=null -> setTab(1)
                    else -> { filtersReset();render() }
                }
            }
        }
        if (::homePage.isInitialized) {
            (homePage.scroll.parent as? ViewGroup)?.removeView(homePage.scroll)
            homePage.invalidateStyle()
        } else homePage=HomePage(this,logos,::openChannel,::menu,::openWorld,{ genres ->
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
        cardDetails = text("",14,muted).apply { padding(5,6); appear(false) }
        content=line(true).apply {
            place(toolbar,MATCH)
            place(find,MATCH)
            place(optionStrip,MATCH,bottom=3)
            if (!channelPanel.layout.bottom) place(channelPanel,MATCH)
            place(deck,MATCH,0,1f)
            place(cardDetails,MATCH)
            if (channelPanel.layout.bottom) place(channelPanel,MATCH)
        }
        bar=line(true)
        home.place(bar,MATCH,0,1f)
    }

    // The toolbar, panel and recycled grid tiles hold drawables made with the old
    // accent. Rebuild them once when leaving settings, keeping the live player.
    private fun refreshHomeAppearance() {
        val query = if (searching) search.text.toString() else null
        val position = grid.selectedItemPosition.takeIf { it >= 0 } ?: grid.firstVisiblePosition
        val focused = if (tv) sections.indexOfFirst { it.hasFocus() } else -1
        home.removeAllViews()
        buildHome()
        adapter.reception = reception
        resize()
        if (query != null) {
            toolbar.appear(false)
            find.appear(true)
            search.setText(query)
            search.setSelection(query.length)
        }
        render(false)
        if (position in 0 until adapter.count) grid.setSelection(position)
        if (focused >= 0 && !isPlayingFull) sections[focused].requestFocus()
    }

    private fun resize() {
        lastNavStyle = -1
        val rail=useRail
        bar.removeAllViews()
        navigation.removeAllViews()
        bar.orientation=if(rail) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        navigation.orientation=if(rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        navigation.background=shape(if (rail) 0 else 0xff10151e.toInt(),0)
        navigation.gravity=if(rail) Gravity.CENTER_VERTICAL else Gravity.CENTER
        navigation.padding(if(rail) 6 else 3, 5)
        val buttonHeight = ((resources.configuration.screenHeightDp - 58)/5 - 4)
            .coerceIn(42,if (compactTvControls()) 58 else 66)
        sections.take(if (rail) 5 else 4).forEach { t ->
            if(rail) navigation.place(t,MATCH,dp(buttonHeight),bottom=4)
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

    private var channelView=0
    private fun updateNextOnTv() {
        if (!tv) return
        val label = channelPanel.next
        val channel = if (tab == 1 && !adultSection && grid.hasFocus())
            adapter.channels.getOrNull(grid.selectedItemPosition) else null
        val now = System.currentTimeMillis()
        if (cardDetails.visibility == View.VISIBLE) {
            cardDetails.text = channel?.let { c ->
                listOfNotNull(c.name,c.bestHeight.takeIf { it > 0 }?.let { "${it}p" },
                    Labels.sourceCount(c.sources.size),adapter.shows[c.id]?.displayTitle).joinToString("   ·   ")
            } ?: tr("Выберите канал, чтобы увидеть подробности","Select a channel to see details")
        }
        val next = channel?.let { c ->
            if (adapter.shows[c.id]?.onAir(now) == true) schedule.next(c.id, now) else null
        }
        label.text = if (next == null) "" else tr("Далее", "Up next") + "  " +
            next.hours().substringBefore('–') + "   " + next.displayTitle
    }

    private var previewTask:Runnable?=null
    private fun cancelPreview(close:Boolean=true) {
        previewTask?.let(main::removeCallbacks)
        previewTask=null
        if (close && playbackScreen?.player?.previewing == true) {
            screen.hide()
            reserveMini()
        }
    }

    private fun preview(c:Channel, manual:Boolean) {
        cancelPreview(false)
        if (isPlayingFull || c.restricted || (playerVisible && playbackScreen?.player?.previewing != true) || adultSection || tab!=1) return
        if (Performance.light) { if (manual) message(tr("Предпросмотр отключён в экономном режиме","Preview disabled in Light mode"));return }
        if (!manual && (!autoCheck() || !prefs.getBoolean("preview.auto",false) || channelView!=2)) return
        val task=Runnable {
            if (!active || isPlayingFull || tab!=1 || adultSection || isDestroyed ||
                preferencesPanel?.isShowing==true || dialog?.isShowing==true || byId[c.id]?.restricted!=false) return@Runnable
            if (!manual && (!grid.hasFocus() || adapter.channels.getOrNull(grid.selectedItemPosition)?.id!=c.id ||
                    !autoCheck() || channelView!=2)) return@Runnable
            screen.preview(c)
            reserveMini()
        }
        previewTask=task
        main.postDelayed(task,if (manual) 0L else 1500L)
    }

    internal fun channelRegionLabel(): String = Labels.area(filters.region).ifEmpty {
        Labels.compactCountry(filters.country).ifBlank { tr("Все страны","All countries") }
    }

    internal fun availableCardWidth(): Int =
        catalogWidth(tv,useRail) - ((home.paddingLeft + home.paddingRight) / resources.displayMetrics.density).toInt()

    private fun updateColumns(notify: Boolean = true) {
        val cards = tab == 1 && channelView == 0 && !adultSection
        val size = cardLayout(availableCardWidth(),resources.configuration.fontScale,cardSize)
        val columns = when {
            miniVisible || (tab == 1 && !cards && !adultSection) -> 1
            cards -> size.columns
            else -> ((resources.configuration.screenWidthDp - (if (useRail) 82 else 0)) / 344).coerceIn(1,4)
        }
        val style = if (miniVisible) CardSize.LARGE else size.style
        val changed = cards != adapter.cards || style != adapter.cardStyle
        adapter.cards = cards
        adapter.cardStyle = style
        if (grid.numColumns != columns) grid.numColumns = columns
        if (changed && notify) adapter.notifyDataSetChanged()
        cardDetails.appear(tv && cards && style != CardSize.LARGE && resources.configuration.screenHeightDp >= 470)
    }

    private fun reserveMini() {
        val w=resources.configuration.screenWidthDp
        val wide=w>=740 || (w>=600 && resources.configuration.screenHeightDp<480)
        val mini=miniVisible
        val reserve=if(mini && wide) dp((w*0.4f).toInt()) else 0
        content.setPadding(dp(pad),dp(if(tv) 8 else 1),dp(pad)+reserve,if(mini && !wide) dp(122) else 0)
        updateColumns()
        if(mini) screen.positionMini(root.width,root.height,home.paddingTop,home.paddingBottom,if(useRail)0 else dp(65))
    }

    private fun toggleMini() {
        if(adultSection || !playerVisible || tour != null) return
        if (playbackScreen?.player?.previewing == true) {
            screen.player.channel?.let { watch(it,adapter.channels) }
            return
        }
        val mini=!miniVisible
        home.appear(mini)
        screen.compact(mini)
        reserveMini()
        if(mini) {
            if(tab==0) tab=1
            render(false)
            focusContent()
            val playing = screen.player.channel?.id
            val position = adapter.channels.indexOfFirst { it.id == playing }
            if (position >= 0) grid.setSelection(position)
        }
    }

    private fun focusContent() {
        if (isPlayingFull) return
        if(tab==0) homePage.first?.requestFocus()
        else if(adapter.count==0) empty.requestFocus() else grid.requestFocus()
    }

    private var lastNavStyle = -1
    private val sectionIcons = intArrayOf(R.drawable.ic_home, R.drawable.ic_channels,
        R.drawable.ic_guide, R.drawable.ic_mine, R.drawable.ic_settings)
    private fun updateNav() {
        navigation.appear(!adultSection && !searching)
        topSettings.appear(!useRail || searching || adultSection)
        val style = tab * 4 + (if (tv && expanded) 2 else 0) + (if (resources.configuration.screenWidthDp < 360) 1 else 0)
        if (style == lastNavStyle) return
        lastNavStyle = style
        sections.forEachIndexed { index,v ->
            val selected=index==tab
            val color=if(selected) mint else muted
            val large=tv && expanded
            v.textSize=if(large) 16f else if(tv) 13f else if(resources.configuration.screenWidthDp<360) 10f else 11f
            v.padding(if(large) 12 else 0,1)
            v.gravity=if(large) Gravity.CENTER_VERTICAL else Gravity.CENTER
            v.symbol(sectionIcons[index],color,22,!large)
            if (tv) {
                if (!large) {
                    // TextView pins its top drawable to the padding, independent of text gravity.
                    val width = v.paint.measureText(v.text.toString())
                    if (width > dp(62)) v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,v.textSize*dp(62)/width)
                    val inset = ((v.layoutParams.height - dp(25) - v.lineHeight)/2).coerceAtLeast(0)
                    v.setPadding(0,inset,0,inset)
                }
                v.background=focusBackground(0,14,selected)
                val colors=focusColors(color)
                v.setTextColor(colors)
                v.compoundDrawableTintList=colors
            } else {
                v.background=states(if(selected) deep else 0,14)
                v.setTextColor(color)
            }
        }
    }

    override fun onConfigurationChanged(config:Configuration) {
        super.onConfigurationChanged(config)
        val popup = preferencesPanel
        if (popup?.isShowing == true && popup.wide != (tv || config.screenWidthDp >= 670)) {
            val page = popup.section
            popup.dismiss()
            settings(page)
        }
        resize()
        playbackScreen?.resize()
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
        if(adultSection) {message(tr("В закрытом разделе доступен только ввод с клавиатуры", "Only keyboard input is available here")); return}
        val request=android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,tr("ru-RU", "en-US"))
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,tr("Название канала или передачи", "Channel or programme title"))
        try { startActivityForResult(request,341) }
        catch (_:Exception) { message(tr("На устройстве нет службы распознавания речи", "Speech recognition is unavailable on this device"));keyboard(true) }
    }

    private fun pickSpeechZip(model: SpeechModel) {
        prefs.edit().putString("speech.pendingZip",model.id).apply()
        try {
            val picker = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(picker,342)
        } catch (_: Exception) {
            prefs.edit().remove("speech.pendingZip").apply()
            message(tr("На устройстве нет приложения для выбора файлов","No document picker is available"))
        }
    }

    @Deprecated("Legacy Android activity results")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode==346 || requestCode==347) {
            if (resultCode==RESULT_OK && data?.data!=null) importFile(data.data!!,requestCode==347)
            return
        }
        if (requestCode == 348) {
            val release = requestedExport
            requestedExport = null
            val target = data?.data
            main.post {
                if (isDestroyed || !active || adultSection) return@post
                settings(SettingsPage.UPDATES)
                if (resultCode == RESULT_OK && target?.scheme == "content" && release != null)
                    downloadApk(release,target)
            }
            return
        }
        if (requestCode == 342) {
            val id = prefs.getString("speech.pendingZip",null) ?: return
            prefs.edit().remove("speech.pendingZip").apply()
            val speech = SpeechModels.get(this)
            val model = speech.list.firstOrNull { it.id == id } ?: return
            val uri = data?.data
            if (resultCode == RESULT_OK && uri?.scheme == "content") speech.install(model,uri)
            else if (resultCode == RESULT_OK) message(tr("Выберите ZIP в «Загрузках»","Choose a ZIP from Downloads"))
            main.post {
                if (active && !isDestroyed) {
                    settings(SettingsPage.SPEECH)
                    preferencesPanel?.revealModel(id)
                }
            }
        }
        if(requestCode==341) {
            if (resultCode==RESULT_OK && !adultSection) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                if (!searching) showSearch(true)
                search.setText(it)
                search.setSelection(it.length)
                keyboard(false)
            }
        }
    }

    private fun applyChannels(result: ChannelIndex) {
        catalog = result
        readPersonalGuide(channels)
        if (channels.none { !it.restricted && it.country == filters.country }) filters = Filters(country="")
        if(filters.region.isNotEmpty() && channels.none {it.country==filters.country && filters.region in it.regions}) filters=Filters(country=filters.country)
        // Start reading cached listings before binding the first screen.
        loadGuide(network = autoCheck())
        render()
        if (!reportedCatalogue && channels.isNotEmpty()) {
            reportedCatalogue = true
            root.postOnAnimation { if (!isDestroyed) reportFullyDrawn() }
        }
        launchChannel()
        if (tv && !searching && !channelPanel.hasFocus() && !navigation.hasFocus() && !options.hasFocus() && !search.hasFocus() && !grid.hasFocus() && !isPlayingFull && dialog?.isShowing != true && preferencesPanel?.isShowing != true)
            focusContent()
        queueChecks()
    }

    private var reportedCatalogue = false
    private fun refresh(manual: Boolean, direct: Boolean = false) {
        if (refreshing) { if (manual) message(tr("Обновление уже идёт", "Already refreshing")); return }
        settingsState.catalogueBusy = true
        settingsState.catalogueFeedback = ""
        preferencesPanel?.refreshUpdates()
        if (manual && preferencesPanel?.showingUpdates != true) message(tr("Обновляем каталог в фоне", "Refreshing the catalogue"))
        val needsRows = channels.isEmpty()
        worker.execute {
            val result = runCatching {
                (repository.refresh(direct) ?: if (needsRows) repository.load() else null)?.let(::ChannelIndex)
            }
            main.post {
                if (isDestroyed) return@post
                settingsState.catalogueBusy = false
                settingsState.catalogueFeedback = result.fold({
                    if (it == null) tr("Каталог уже актуален","Catalogue is up to date")
                    else tr("Каталог обновлён","Catalogue updated")
                }, { tr("Не удалось обновить. Сохранён прежний каталог.","Refresh failed. Kept the previous catalogue.") })
                preferencesPanel?.refreshUpdates()
                result.onSuccess {
                    if (it != null) {
                        if (playerVisible) pending = it else applyChannels(it)
                    }
                    queueChecks()
                }
                if (manual && preferencesPanel?.showingUpdates != true) message(settingsState.catalogueFeedback)
            }
        }
    }


    private fun filtersReset() {
        confirmedOnly=false
        filters=filters.copy(genres=emptySet(),
            onlineOnly=false,minHeight=0,category="")
    }
    private fun picker()=FiltersPanel(this,tv,channels,adultSection,filters,{ dialog=it }) { result ->
        val changed=result.country!=filters.country || result.zone!=filters.zone || result.region!=filters.region ||
            result.national!=filters.national
        val countryChanged = result.country != filters.country
        filters=result
        if (countryChanged) translateGuide()
        if (countryChanged && !adultSection) loadGuide(network = autoCheck() || tab == 2 || searching)
        if(changed) {
            subset=null
            if(!adultSection) prefs.edit().putString("country",result.country).putString("region",result.region)
                .putString("zone",result.zone).putBoolean("national",result.national).apply()
            if(tab==3) tab=1
            if(scope(result).isEmpty()) filtersReset()
        }
        render()
    }

    private fun good(c:Channel) = when(health.signal(c)) {
        Signal.RESPONDS,Signal.VIDEO -> true
        else -> false
    }

    private fun scope(f:Filters): List<Channel> {
        val simple=f.copy(query="",guideOnly=false,onlineOnly=false,favoritesOnly=false)
        val rows=catalog.forCountry(f.country).filter { it.restricted==adultSection && simple.matches(it,adultSection,favorites) }
        return if(f.national && f.region.isNotBlank()) rows.sortedBy { f.region !in it.regions } else rows
    }

    private fun byShelf(base: List<Channel>, kind:Shelf,now:Long):List<Channel> =
        when(kind) {
            Shelf.DEVICE -> deviceList(base,now)
            Shelf.RECENT -> recent.mapNotNull { byId[it] }.filter { !it.restricted }
            Shelf.PICKS -> picks(base,schedule,if (tab == 2 && guideTime > now) guideTime else now,favorites,recent,byId)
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

    private fun openWorld(code: String?) {
        // A trip from the home row never replaces the saved country, region or feed time.
        fun visit(country: String) {
            if (adultSection || tab != 0) return
            worldReturnTag = HomePage.worldTag(code)
            filters = Filters(country = country)
            confirmedOnly = false
            setTab(1)
            loadGuide(network = autoCheck())
        }
        if (code == null) picker().browseCountries(::visit) else visit(code)
    }

    private fun setTab(index:Int) {
        // Hiding the previous page can temporarily give the side menu focus.
        val fromMenu = tv && navigation.hasFocus()
        cancelPreview()
        tab=index
        reserveMini()
        subset=null
        guideTime=0
        val restore = if (index == 0) worldReturnTag else null
        if(!adultSection && (index==0 || index==3)) {
            filters=savedFilters()
            worldReturnTag=null
        }
        if (restore != null) loadGuide(network = autoCheck())
        if(index==2) loadGuide()
        if (translation.target.isNotEmpty() && schedule.shows.isNotEmpty()) translateGuide()
        render()
        if(index==0 && restore == null) homePage.scroll.post { homePage.scroll.scrollTo(0,0) }
        if (tv) {
            if (fromMenu) sections[index].requestFocus()
            else if (restore == null || homePage.body.findViewWithTag<View>(restore)?.requestFocus() != true)
                focusContent()
        }
    }

    private fun chooseChannelLayout(cardsOnly: Boolean = false) {
        val sizes = CardSize.entries
        val entries = sizes.map { cardSizeLabel(it,availableCardWidth(),resources.configuration.fontScale) } +
            if (cardsOnly) emptyList() else listOf(tr("Список","List"),tr("Обзор с предпросмотром","Browse with preview"))
        val current = if (cardsOnly || channelView == 0) cardSize.ordinal else sizes.size + channelView - 1
        val title = if (cardsOnly) tr("Размер карточек","Card size") else tr("Вид каналов","Channel layout")
        choose(title,entries,current) { i ->
            val mode = if (i < sizes.size) 0 else i - sizes.size + 1
            if (mode == 2 && Performance.light) {
                message(tr("Включите сбалансированный режим для предпросмотра","Choose Balanced to enable preview"))
                return@choose
            }
            val position = if (grid.hasFocus()) grid.selectedItemPosition else grid.firstVisiblePosition
            cancelPreview()
            channelView = mode
            prefs.edit().apply {
                putInt("channelView",mode)
                if (mode == 0) putString(CardSize.KEY,sizes[i].name)
            }.apply()
            reserveMini()
            render(false)
            if (tab == 1 && position in adapter.channels.indices) grid.setSelection(position)
            if (mode == 2) {
                message(if(tv) tr("Меню канала → Предпросмотр. Автозапуск доступен в настройках.","Channel menu → Preview. Auto preview is in settings.")
                    else tr("Коснитесь канала для обзора, ещё раз — для просмотра","Tap once to preview, again to watch"))
            }
            if (tv && !cardsOnly) grid.post { if (tab == 1 && !isPlayingFull) focusContent() }
        }
    }

    private fun layoutLabel(): String = when (channelView) {
        1 -> tr("Список","List")
        2 -> tr("Обзор","Browse")
        else -> {
            val n = if (miniVisible) 1 else cardLayout(availableCardWidth(),resources.configuration.fontScale,cardSize).columns
            tr("Вид · $n в ряд","View · $n per row")
        }
    }

    private fun channelButtons(): List<PanelButton> {
        val count = filters.genres.size + if (filters.minHeight > 0) 1 else 0
        val shelf = subset?.takeUnless { it == Shelf.STARTED }
        return channelPanel.layout.order.mapNotNull { tool ->
            when (tool) {
                ChannelTool.LAYOUT -> PanelButton(tool,layoutLabel(),false)
                ChannelTool.FILTERS -> PanelButton(tool,tool.title + if (count > 0) " · $count" else "",count > 0)
                ChannelTool.SIGNAL -> PanelButton(tool,when {
                    filters.onlineOnly -> tr("С сигналом","With signal")
                    automaticSignal && !autoCheck() -> tr("Сигнал · пауза","Signal · paused")
                    automaticSignal -> tr("Сигнал · авто","Signal · auto")
                    else -> tool.title
                },filters.onlineOnly)
                ChannelTool.DEVICE -> PanelButton(tool,shelf?.title ?: tool.title,shelf != null)
                ChannelTool.STARTED -> PanelButton(tool,tool.title,subset == Shelf.STARTED)
                ChannelTool.CAPTIONS -> PanelButton(tool,tool.title,confirmedOnly)
                ChannelTool.TOUR -> if (searching) null else PanelButton(tool,tool.title,false)
            }
        }
    }

    private fun channelAction(tool: ChannelTool) {
        when (tool) {
            ChannelTool.LAYOUT -> chooseChannelLayout()
            ChannelTool.FILTERS -> picker().genres(::good)
            ChannelTool.SIGNAL -> signalMenu()
            ChannelTool.DEVICE -> {
                subset = if (subset == null || subset == Shelf.STARTED) Shelf.DEVICE else null
                if (subset == Shelf.DEVICE) filters = filters.copy(onlineOnly = false)
                render()
            }
            ChannelTool.STARTED -> {
                subset = if (subset == Shelf.STARTED) null else Shelf.STARTED
                render()
            }
            ChannelTool.CAPTIONS -> { confirmedOnly = !confirmedOnly; render() }
            ChannelTool.TOUR -> startTour()
        }
    }

    private fun moreChannelActions(hidden: List<PanelButton>) {
        val actions = linkedMapOf<String, () -> Unit>()
        for ((tool,label,active) in hidden) {
            val name = when {
                tool == ChannelTool.LAYOUT -> tool.title + " · " + label
                tool == ChannelTool.SIGNAL -> label
                active && tool != ChannelTool.FILTERS -> tr("Снять","Clear") + " · " + label
                else -> label
            }
            actions[name] = { channelAction(tool) }
        }
        if (channelButtons().any { it.active }) {
            actions[tr("Сбросить фильтры","Clear filters")] = { subset = null; filtersReset(); render() }
        }
        if (filters.onlineOnly) actions[tr("Проверить ещё","Check more")] = { checkGroup(false) }
        actions[tr("Что значат отметки сигнала?","What do signal labels mean?")] = { signalDialog() }
        actions[tr("Настроить панель","Customize panel")] = { customizePanel() }
        choose(count.text.toString(),actions.keys.toList()) { actions.values.elementAt(it).invoke() }
    }

    private fun customizePanel() {
        dialog = editChannelPanel(channelPanel.layout) { value ->
            val move = value.bottom != channelPanel.layout.bottom
            channelPanel.save(value)
            if (move) {
                content.removeView(channelPanel)
                content.addView(channelPanel,if (value.bottom) content.childCount else content.childCount - 1)
            }
            render(false)
            if (tv) channelPanel.post { channelPanel.focus() }
        }
    }

    private fun updateStrip() {
        val f=filters
        val key=listOf(tab,channelView,subset,mine,if (tab==2) adapter.count else 0,confirmedOnly,f.genres,f.minHeight,f.onlineOnly,guideTime,searching,adultSection,if(tab==2) System.currentTimeMillis()/3600000L else 0L).joinToString()
        val channelsTab = tab == 1 && !adultSection
        val hideTools = searching && resources.configuration.screenHeightDp < 420 && search.hasFocus()
        toolbar.appear(!searching && !(channelsTab && tv))
        if (!tv) {
            channelPanel.location.appear(channelsTab)
            location.appear(!channelsTab)
        }
        channelPanel.appear(channelsTab && !hideTools)
        optionStrip.appear(tab != 0 && !channelsTab && !hideTools)
        if (channelsTab) {
            lastStrip = ""
            channelPanel.bind(location.text.toString(),searching,channelButtons())
            return
        }
        if(lastStrip==key) return
        lastStrip=key
        // Keep the focused view attached. Detaching it makes Android focus the first sidebar entry.
        val focused = options.focusedChild as? TextView
        val oldSlot = options.indexOfChild(focused)
        for (i in options.childCount - 1 downTo 0) {
            if (options.getChildAt(i) !== focused) options.removeViewAt(i)
        }
        var slot = 0
        var kept = false
        val narrow = !tv && resources.configuration.screenWidthDp < 425
        fun chip(label:String, selected:Boolean=false, iconId:Int=0, id:String=label, click:()->Unit) {
            val existing = focused?.takeIf { it.tag == id && !kept }
            val button = existing ?: action(label,click)
            button.apply {
                tag = id
                text = label
                setOnClickListener { click() }
                padding(if (narrow) 9 else 12,5)
                textSize=if (narrow) 13f else 14f
                if(iconId!=0 && !narrow) symbol(iconId,if(selected) mint else muted,18)
                else setCompoundDrawables(null,null,null,null)
                background=states(if(selected) deep else panel,12)
                setTextColor(if(selected) mint else bright)
            }
            if (existing != null) kept = true
            else options.addView(button,slot,LinearLayout.LayoutParams(WRAP,dp(45)).apply { rightMargin=dp(7) })
            slot++
        }
        if(adultSection) {
            chip(tr("Закрыть 18+", "Lock 18+"),true,R.drawable.ic_lock) { relock() }
        } else if(tab==3) {
            if (mine.startsWith("list:")) {
                chip(mine.drop(5).take(22),true,R.drawable.ic_channels) { collections(null) }
                chip(tr("Удалить", "Delete")) { deleteList() }
            }
            chip(tr("Избранное", "Favourites"),mine=="",R.drawable.ic_heart) { mine="";render() }
            if (mine.isEmpty()) chip(tr("Проверить избранное","Check favourites"),false,R.drawable.ic_signal,"favcheck") { checkFavourites() }
            chip(Shelf.DEVICE.title,mine=="device",R.drawable.ic_signal) { mine="device";render() }
            if (channels.any { !it.restricted && it.id.startsWith(PERSONAL) })
                chip(tr("Мой плейлист","My playlist"),mine=="personal") { mine="personal";render() }
            chip(tr("История", "History"),mine=="history") { mine="history";render() }
            chip(tr("Подборки", "Lists"),mine.startsWith("list:")) { collections(null) }
            chip(tr("Напоминания", "Reminders"),false,R.drawable.ic_bell) { reminders() }
            if(mine=="history" && recent.isNotEmpty()) chip(tr("Очистить", "Clear")) {
                dialog=AlertDialog.Builder(this).setTitle(tr("Очистить историю?", "Clear watch history?")).setNegativeButton(tr("Отмена", "Cancel"),null)
                    .setPositiveButton(tr("Очистить", "Clear")) {_,_-> recent=emptyList(); library.store("recent",recent); lastStrip=""; render() }.show()
            }
        } else if(tab==2) {
            if(subset!=null) chip(subset!!.title,true,R.drawable.ic_close,"subset") { subset=null; render() }
            val active=f.genres.isNotEmpty() || f.minHeight>0 || f.onlineOnly
            val label=when(f.genres.size) {
                0 -> tr("Фильтры", "Filters")
                1 -> Labels.category(f.genres.first())
                else -> tr("Жанры · ", "Genres · ")+f.genres.size
            }
            chip(label,active,R.drawable.ic_find,"filters") {picker().genres(::good)}
            if(active) {
                if(f.minHeight>0) chip("HD+",true) { filters=filters.copy(minHeight=0);render() }
                if(f.onlineOnly) chip(tr("Есть сигнал", "Signal found"),true,R.drawable.ic_signal,"signal") { signalDialog() }
                chip(tr("Сбросить", "Reset"),false,R.drawable.ic_close) { filtersReset();render() }
            }
            chip(tr("Сетка","Timeline"),false,R.drawable.ic_channels,"timeline") { timeline(false) }
            chip(tr("Гид","Guide") + " · " + adapter.count,false,R.drawable.ic_guide,"report") { settings(SettingsPage.GUIDE) }
            if (subset != Shelf.PICKS && (recent.isNotEmpty() || favorites.isNotEmpty()))
                chip(Shelf.PICKS.title,id="picks") { subset=Shelf.PICKS;render() }
            chip(tr("Сейчас", "Now"),guideTime==0L) { guideTime=0;render();translateGuide() }
            val start=System.currentTimeMillis()/3600000L*3600000L
            val date=java.text.SimpleDateFormat("HH:mm",java.util.Locale.ROOT)
            for(i in 1..24) {
                val t=start+i*3600000L
                val name=date.format(java.util.Date(t))
                chip(if(name=="00:00") tr("Завтра · 00:00", "Tomorrow · 00:00") else name,t==guideTime, id="time:$t") { guideTime=t;render();translateGuide() }
            }
        }
        if (focused != null && !kept) {
            if (slot > 0) options.getChildAt(oldSlot.coerceIn(0,slot-1)).requestFocus()
            options.removeView(focused)
        }
        options.place(count,WRAP,dp(44),left=5,right=5)
        optionStrip.post {
            if (lastStrip != key || isPlayingFull) return@post
            val button = options.focusedChild
            if (button != null) {
                val edge = (button.right - optionStrip.width + dp(8)).coerceAtLeast(0)
                optionStrip.scrollTo(optionStrip.scrollX.coerceIn(edge,maxOf(edge,button.left)),0)
            } else if (focused == null && (tab != 2 || guideTime == 0L)) optionStrip.scrollTo(0,0)
        }
    }

    private fun render(resetPosition:Boolean=true) {
        if (playbackScreen?.player?.previewing == true && (tab!=1 || adultSection || searching)) cancelPreview()
        val returnToResults = grid.hasFocus() || empty.hasFocus()
        val f=filters
        val now=System.currentTimeMillis()
        if (guideTime in 1..now) guideTime=0L
        val atHome=tab==0 && !adultSection
        val selected=subset
        val scope=if(tab==3) {
            val ids=when {
                mine=="personal" -> channels.filter { it.id.startsWith(PERSONAL) }.map { it.id }
                mine=="device" -> deviceList(channels,now).map { it.id }
                mine=="history" -> recent
                mine.startsWith("list:") -> library.ids(mine.drop(5))
                else -> publicFavourites(ordered,favorites,byId).map { it.id }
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
            (tab != 1 || adultSection || !confirmedOnly || reception.captions(c)) && (tab!=2 || show!=null) && (!f.onlineOnly || good(c)) &&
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
        updateColumns(notify = false)
        adapter.favorites=favorites
        adapter.shows=shows
        if (!atHome || returnToResults) adapter.notifyDataSetChanged()
        if(resetPosition && !atHome) grid.setSelection(0)
        if(atHome) {
            val shelves=linkedMapOf<Shelf,List<Channel>>()
            for(kind in Shelf.values()) {
                if (kind == Shelf.LOCAL && f.country.isBlank()) continue
                if (kind == Shelf.PICKS && favorites.isEmpty() && recent.isEmpty()) continue
                if (schedule.shows.isEmpty() && kind in listOf(Shelf.PICKS,Shelf.LIVE,Shelf.STARTED,Shelf.SOON,Shelf.HOUR)) continue
                val section=byShelf(scope,kind,now)
                if (section.isNotEmpty()) shelves[kind]=section
            }
            homePage.bind(shelves,schedule,now,!useRail || miniVisible,resetPosition,countries,f.country,tv,f.region)
        }
        homePage.scroll.appear(atHome && scope.isNotEmpty())
        grid.appear(!atHome && rows.isNotEmpty())
        empty.appear(if(atHome) scope.isEmpty() else rows.isEmpty())
        empty.text=when {
            channels.isEmpty() -> tr("Открываем каталог…", "Opening channels…")
            (tab==3 && mine=="device" || tab==1 && subset==Shelf.DEVICE) -> tr("Здесь появятся каналы после 30 секунд непрерывного просмотра в этой сети.","Watch a channel continuously for 30 seconds on this network to add it here.")
            tab==3 -> tr("Здесь пока пусто. Откройте каналы и нажмите на сердце или удерживайте OK.", "Nothing here yet. Tap the heart on a channel or hold OK.")
            tab==2 && guideBusy -> tr("Загружаем телепрограмму…", "Loading guide…")
            tab==2 && subset==Shelf.PICKS -> tr("Для этого времени нет подходящих передач. Снимите фильтр «Для вас».","No matches at this time. Clear For you.")
            tab==2 && !schedule.hasCurrent(now) -> tr("Программа недоступна. Нажмите для обновления.", "Guide unavailable. Select to retry.")
            tab==2 && scope.none { it.id in schedule.shows } -> tr("Для выбранных каналов нет программы. Смените регион или фильтры.", "No listings for these channels. Change your region or filters.")
            f.onlineOnly && health.running -> tr("Проверяем источники… ", "Checking sources… ")+health.completed+" / "+health.total
            confirmedOnly && tab == 1 && !adultSection -> tr("Здесь ещё не встречались субтитры. Нажмите, чтобы снять фильтр CC.", "No captions seen here yet. Select to clear the CC filter.")
            f.onlineOnly -> tr("Нет подтверждённых эфиров. Нажмите для проверки.", "No confirmed streams. Select to check.")
            f.query.isNotBlank() && guideBusy -> tr("Загружаем программу для поиска…", "Loading listings for search…")
            searching -> tr("Совпадений нет. Измените запрос или закройте поиск.", "No matches. Change your query or close search.")
            selected!=null -> tr("Передач пока нет. Нажмите, чтобы открыть каналы.", "No shows yet. Select to open channels.")
            else -> tr("Совпадений нет. Нажмите, чтобы снять фильтры и сохранить страну и регион.", "No matches. Select to clear filters and keep your region.")
        }
        val placeName = channelRegionLabel()
        location.text=if(adultSection) "18+" else if(!useRail && placeName.endsWith(" область"))
            placeName.removeSuffix(" область")+" обл." else placeName
        location.contentDescription=tr("Мой регион · ", "My region · ")+placeName
        lock.appear(adultSection)
        if (returnToResults && !atHome && !isPlayingFull && !search.hasFocus()) {
            if (rows.isEmpty()) empty.requestFocus() else grid.requestFocus()
        }
        updateNav()
        updateStrip()
        updateCount()
        updateNextOnTv()
        if (resetPosition) queueChecks()
    }

    private fun autoCheck() = runCatching {
        val cm = connectivity ?: return false
        cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }.getOrDefault(false)

    private fun queueChecks() {
        main.removeCallbacks(checkVisible)
        if (active && !adultSection && !filters.onlineOnly && automaticSignal) main.postDelayed(checkVisible, 650L)
    }

    private fun updateCount() {
        val label = when {
            adultSection -> adapter.count.toString()
            health.running -> (if (resources.configuration.screenWidthDp <= 380) tr("Сеть  ", "Network  ") else tr("Проверка  ", "Checking  ")) + health.completed + "/" + health.total
            filters.onlineOnly && tab == 1 -> tr("Найдено ","Found ") + adapter.count
            guideBusy -> tr("Программа…", "Guide…")
            else -> Labels.channelCount(adapter.count)
        }
        if (count.text != label) count.text = label
        if (tab == 1 && !adultSection && channelPanel.count.text != count.text)
            channelPanel.count.text = count.text
    }

    private fun showListings(country: String, result: Schedule) {
        if (result.shows.isEmpty() || isDestroyed) return
        guides.remove(country)
        guides[country] = result
        while (guides.size > 3) {
            val oldest = guides.keys.first()
            guides.remove(oldest)
            guideAttempt.remove(oldest)
        }
        mergeSchedules()
        translateGuide()
        preferencesPanel?.refreshGuide()
        if (playerVisible) screen.refreshInfo()
        programmeSheet?.refresh(schedule,guideBusy)
        if (!isPlayingFull && programmeSheet == null && preferencesPanel?.isShowing != true) render(false)
    }

    private fun loadGuide(force: Boolean = false, network: Boolean = true, country: String = guideCountry()) {
        val now = System.currentTimeMillis()
        if (channels.isEmpty() || adultSection || country=="ZZ") return
        if (guideBusy) {
            if (force || !pendingForce) pendingCountry = country
            pendingGuide = pendingGuide || network
            pendingForce = pendingForce || force
            return
        }
        if (Guide.sources(country).isEmpty()) {
            if (force) message(tr("Для этой страны пока нет программы","No guide for this country yet"))
            return
        }
        val interval = if (guides[country]?.hasCurrent(now) == true) 3600000L else 180000L
        if (!force && now - (guideAttempt[country] ?: 0L) in 0 until interval) return
        val snapshot = catalog.forCountry(country)
        if (network) guideAttempt[country] = now
        guideBusy = true
        settingsState.guideFeedback = Labels.country(country)
        settingsState.guideTransfer = TransferStatus(tr("Чтение программы…","Reading guide…"))
        preferencesPanel?.refreshGuide()
        preferencesPanel?.refreshUpdates()
        updateCount()
        val preferred = translation.target.ifBlank { Lang.locale.language }
        epgWorker.execute {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val result = runCatching {
                Guide.load(filesDir, snapshot, force, network, country, { progress ->
                    main.post {
                        settingsState.guideTransfer = progress
                        preferencesPanel?.redrawProgress()
                    }
                },preferred,{ partial -> main.post { showListings(country,partial) } },epgWorker) { assets.open("local-guide.bin") }
            }.getOrNull()
            main.post {
                if (isDestroyed) return@post
                guideBusy = false
                settingsState.guideTransfer = null
                settingsState.guideFeedback = ""
                if (result != null && result.shows.isNotEmpty()) showListings(country,result)
                val retry = pendingGuide || (!network && guides[country]?.hasCurrent(now) != true && (tab == 2 || searching))
                val again = pendingForce
                val nextRegion = pendingCountry
                pendingCountry = null
                pendingGuide = false
                pendingForce = false
                if (retry || nextRegion != null) loadGuide(again,retry,nextRegion ?: guideCountry())
                programmeSheet?.refresh(schedule,guideBusy)
                if (result?.shows.isNullOrEmpty() && !isPlayingFull && programmeSheet == null && preferencesPanel?.isShowing != true) render(false)
                if (force && active && !adultSection) {
                    val count = guides[country]?.shows.orEmpty().count { (_, shows) -> shows.any { it.onAir(System.currentTimeMillis()) } }
                    val feedback = if (count > 0) tr("Каналов с программой сейчас — ", "Channels with current listings — ") + count else tr("Нет свежей программы", "No current listings")
                    if (!guideBusy) settingsState.guideFeedback = Labels.country(country) + " · " + feedback
                    if (country == guideCountry() && preferencesPanel?.isShowing != true) message(feedback)
                }
                preferencesPanel?.refreshGuide()
                preferencesPanel?.refreshUpdates()
            }
        }
    }

    private fun checkFavourites() {
        if (adultSection) return
        val list = publicFavourites(ordered,favorites,byId)
        if (list.isEmpty()) { message(tr("Добавьте каналы в избранное","Add channels to favourites first")); return }
        val window = AlertDialog.Builder(this).setTitle(tr("Сигнал в избранном","Favourite channels"))
            .setMessage(tr("Начинаем проверку…","Starting checks…")).setNegativeButton(tr("Закрыть","Close"),null).show()
        dialog = window
        val failed = mutableListOf<String>()
        var checked = 0
        var confirmed = 0
        fun next() {
            if (isDestroyed || !window.isShowing || adultSection) return
            val group = list.subList(checked,minOf(checked + 6,list.size))
            if (group.isEmpty()) return
            if (group.any { health.checking(it) }) {
                main.postDelayed({ next() },400)
                return
            }
            health.check(group,true) {
                if (!window.isShowing || isDestroyed) return@check
                checked += group.size
                confirmed += group.count(::good)
                failed += group.filter { health.signal(it) == Signal.FAILED }.map { it.name }
                val unknown = checked - confirmed - failed.size
                val report = tr("Проверено","Checked") + "  $checked / " + list.size +
                    tr("\nЕсть сигнал · ","\nSignal found · ") + confirmed +
                    tr("\nНет ответа · ","\nNo response · ") + failed.size +
                    if (unknown > 0) tr("\nОстались непроверенные адреса · ","\nUnchecked sources remain · ") + unknown else ""
                window.setMessage(report + if (failed.isEmpty()) "" else "\n\n" + failed.take(12).joinToString("\n"))
                adapter.refreshVisible(grid)
                next()
            }
        }
        main.removeCallbacks(checkVisible)
        next()
    }

    private fun signalMenu() {
        val auto = when {
            !automaticSignal -> tr("Выкл","Off")
            filters.onlineOnly -> tr("Пауза · включён фильтр","Paused · filter active")
            !autoCheck() -> tr("Пауза · лимитная сеть","Paused · metered network")
            else -> tr("Вкл","On")
        }
        choose(tr("Сигнал","Signal"),listOf(
            tr("Проверить сейчас · до 36 каналов","Check now · up to 36 channels"),
            if (filters.onlineOnly) tr("Показать все каналы","Show all channels")
                else tr("Показать только с сигналом","Show only channels with signal"),
            tr("Автопроверка","Auto-check") + " · " + auto,
            tr("Проверить выбранную группу","Check a group"),
            tr("Что означают отметки?","What do the labels mean?")
        )) { index ->
            when (index) {
                0 -> checkGroup(false)
                1 -> {
                    filters = filters.copy(onlineOnly = !filters.onlineOnly)
                    render()
                }
                2 -> {
                    fun setAuto(enabled: Boolean) {
                        prefs.edit().putBoolean("probe.visible",enabled).apply()
                        probePreferenceChanged()
                        message(when {
                            !enabled -> tr("Автопроверка выключена","Auto-check off")
                            !autoCheck() -> tr("Проверка начнётся в безлимитной сети","Checks start on an unmetered network")
                            filters.onlineOnly -> tr("Включено. Для проверки вернитесь ко всем каналам","Enabled. Show all channels to run checks")
                            else -> tr("Автопроверка включена","Auto-check on")
                        })
                    }
                    if (automaticSignal) setAuto(false)
                    else dialog = AlertDialog.Builder(this)
                        .setTitle(tr("Включить автопроверку?","Enable automatic checks?"))
                        .setMessage(autoCheckNotice())
                        .setPositiveButton(tr("Включить","Enable")) { _,_ -> setAuto(true) }
                        .setNegativeButton(tr("Отмена","Cancel"),null).show()
                }
                3 -> checkMenu()
                4 -> signalDialog()
            }
        }
    }

    private fun checkGroup(force: Boolean) {
        if (adultSection || isPlayingFull) return
        if (checkingAutomatically) {
            health.stopChecks()
            checkingAutomatically = false
        }
        val scope = filters.copy(onlineOnly = false)
        val now = System.currentTimeMillis()
        val group = if (tab == 1 && !filters.onlineOnly) adapter.channels else catalog.forCountry(scope.country).filter { c ->
            !c.restricted && scope.matches(c, false, favorites, if (scope.query.isBlank())
                schedule.current(c.id, now) else schedule.match(c.id, scope.query, now))
        }
        val candidates = group.filter { !it.restricted && !health.checking(it) && (force || health.signal(it) == Signal.UNKNOWN) }
        val batch = manualCheckTargets(candidates,if (tab == 1) visibleGrid() else emptyList())
        val initial = filters
        health.check(batch, force) {
            if (active && !isPlayingFull && !adultSection && tab == 1 && filters == initial && batch.isNotEmpty()) {
                message(tr("Проверено · ","Checked · ") + batch.size + tr("   С сигналом · ","   With signal · ") + batch.count(::good))
            }
            queueChecks()
        }
        updateCount()
        if (batch.isEmpty() && !health.running) message(tr("Нет непроверенных каналов","No unchecked channels"))
    }

    private fun signalDialog() {
        dialog = AlertDialog.Builder(this).setTitle(tr("Проверка сигнала", "Check signal"))
            .setMessage(tr(
                "Есть сигнал — источник ответил. Для HLS получен фрагмент, для DASH — описание потока.\n" +
                "Есть видео — плеер показал первый кадр.\n" +
                "Стабильно — 30 секунд без остановок. Надёжный — три таких просмотра.\n" +
                "Нет ответа — проверка не удалась. Канал можно открыть вручную.\n\n" +
                "«С сигналом» показывает результаты проверки за последние 30 минут. «Работает у меня» учитывает стабильные просмотры за 7 дней в этой сети.\n\n" +
                "За раз проверяем до 36 каналов. Автопроверка доступна в меню «Сигнал».",
                "Signal found — received an HLS segment or a DASH manifest.\n" +
                "Video found — the player displayed a frame.\n" +
                "Stable — 30 seconds without stalls. Reliable — three such views.\n" +
                "No response — the check failed. You can still try playing the channel.\n\n" +
                "With signal shows checks from the past 30 minutes. Works for me uses stable playback on this network in the past 7 days.\n\n" +
                "Check up to 36 channels at a time. Enable auto-check in the Signal menu."))
            .setPositiveButton(tr("Проверить ещё", "Check more")) { _, _ -> checkGroup(false) }
            .setNeutralButton(tr("Заново", "Recheck")) { _, _ -> checkGroup(true) }
            .setNegativeButton(tr("Закрыть", "Close"), null).show()
    }


    private fun openResult(position: Int) {
        val c = adapter.channels.getOrNull(position) ?: return
        if (tab==1 && channelView==2 && !adultSection && !tv && !Performance.light &&
            (!playerVisible || playbackScreen?.player?.previewing == true && screen.player.channel?.id!=c.id)) {
            preview(c,true)
            return
        }
        if (tab == 2) programmes(c) else openChannel(c, adapter.channels, adapter.shows[c.id])
    }

    private fun date(show: Show): String =
        java.text.SimpleDateFormat("EEE, d MMM", Lang.locale).format(java.util.Date(show.start)) + "   " + show.hours()

    private fun openChannel(c: Channel, list: List<Channel>, show: Show?) {
        if (c.restricted || show == null || show.start <= System.currentTimeMillis()) {
            if (show != null && show.end <= System.currentTimeMillis()) { render(false); programmes(c) }
            // A lightweight probe may fail on a server that accepts normal player requests.
            else watch(c, list)
            return
        }
        val reminder = Reminder(c.id, c.name, show)
        val enabled = Reminder.pending(this).any { it.key == reminder.key }
        val detail = listOfNotNull(show.original.takeIf { it != show.displayTitle },
            show.translatedDescription.ifBlank { show.description }.takeIf { it.isNotBlank() }).joinToString("\n")
        val builder = AlertDialog.Builder(this).setTitle(show.displayTitle)
            .setMessage(c.name + "\n" + date(show) + "\n" + detail + "\n" +
                if (enabled) tr("Напоминание включено", "Reminder set") else tr("Уведомим примерно за пять минут до начала.", "We’ll notify you about five minutes before the start."))
            .setNegativeButton(tr("Назад", "Back"), null)
            .setNeutralButton(tr("В эфир", "Watch live")) { _, _ -> watch(c, list) }
            .setPositiveButton(if (enabled) tr("Удалить", "Delete") else tr("Напомнить", "Remind me")) { _, _ ->
                if (enabled) {
                    reminder.set(this, false)
                    message(tr("Напоминание удалено", "Reminder removed"))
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

    private var activeTimeline:AlertDialog?=null
    private fun timeline(compact:Boolean) {
        if(adultSection || compact && !isPlayingFull) return
        val now=System.currentTimeMillis()
        val snapshot=schedule
        val source=if (compact) (playbackList+scope(filters)).distinctBy { it.id } else
            if (filters.query.isNotEmpty() || subset!=null) adapter.channels else scope(filters)
        val rows=source.filter { !it.restricted && (!filters.onlineOnly || good(it)) &&
            snapshot.shows[it.id]?.any { show -> show.end>now }==true }
        if(rows.isEmpty()) {
            loadGuide()
            message(if(guideBusy) tr("Загружаем телепрограмму…","Loading listings…") else tr("Нет программы для выбранных каналов","No listings for these channels"))
            return
        }
        val channel=if(compact) screen.player.channel?.id else adapter.channels.getOrNull(grid.selectedItemPosition)?.id
        val board=airGrid(rows,snapshot,compact,channel,if(compact) now else maxOf(now,guideTime),favorites,logos,
            { c,s -> openChannel(c,rows,s) },::programmes) { at,focus ->
            if (translation.target.isNotEmpty()) translation.apply(snapshot,guideCountry(),
                rows.associate { it.id to it.country },focus,at)
        }
        activeTimeline=board
        board.setOnDismissListener {
            if (activeTimeline===board) activeTimeline=null
            if (active && !isPlayingFull && tab==2 && !isDestroyed)
                options.findViewWithTag<View>("timeline")?.requestFocus()
        }
    }

    private fun programmes(c: Channel) {
        if (c.restricted || adultSection) return
        if (schedule.current(c.id,System.currentTimeMillis()) == null) loadGuide(country=c.country)
        val list = if (isPlayingFull) playbackList else adapter.channels
        val alerts = { Reminder.pending(this).filter { it.id == c.id }.map { it.show.start }.toSet() }
        val sheet = ProgrammeSheet(this,c,alerts,if (tab==2 && !isPlayingFull) guideTime else 0L,
            { show -> openChannel(c,list,show) },
            { loadGuide(true,country=c.country) },
            { settings(SettingsPage.GUIDE,c.country) }, { settings(SettingsPage.SUBTITLES,c.country) },
            { show,remove ->
                val reminder = Reminder(c.id,c.name,show)
                if (remove) {
                    reminder.set(this,false)
                    message(tr("Напоминание удалено","Reminder removed"))
                } else enableReminder(reminder)
            }, {
                guideReport(listOf(c),schedule,c.country,System.currentTimeMillis(),
                    prefs.getString("guide.from."+c.country,"").orEmpty(),translation.target,Languages.shared.installed).missing
            })
        programmeSheet = sheet
        dialog = sheet.show(schedule,guideBusy).also { window ->
            window.setOnDismissListener {
                if (programmeSheet === sheet) {
                    programmeSheet = null
                    if (active && !isPlayingFull && !isDestroyed) render(false)
                }
            }
        }
        if (c.id in schedule.shows) translateGuide(c.id)
    }

    private fun reminders() {
        val list = Reminder.pending(this).filter { byId[it.id]?.restricted == false }
        if (list.isEmpty()) {
            message(tr("Выберите будущую передачу в программе и нажмите «Напомнить»", "Choose an upcoming show in Guide and select Remind me"))
            return
        }
        choose(tr("Напоминания", "Reminders"), list.map { it.show.title + "\n" + it.name + "  ·  " + date(it.show) }) { index ->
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
        if (!Reminder.channel(this)) { message(tr("Включите уведомления в настройках Android", "Enable notifications in Android settings")); return }
        item.set(this, true)
        programmeSheet?.refresh(schedule,guideBusy)
        message(tr("Напоминание добавлено", "Reminder added"))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 342) return
        val item = waiting ?: return
        waiting = null
        if (results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) enableReminder(item)
        else message(tr("Без разрешения напоминание не сработает", "Permission is required for reminders"))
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
        preferencesPanel?.dismiss()
        intent.removeExtra("channel")
        if (adultSection) return
        val c = byId[id]?.takeUnless { it.restricted } ?: return
        dialog?.dismiss()
        watch(c,scope(filters).takeIf { c in it } ?: listOf(c))
    }

    private fun menu(c: Channel) {
        if (c.restricted) { watch(c, adapter.channels); return }
        val choices = linkedMapOf<String, () -> Unit>()
        choices[tr("Смотреть", "Watch")] = { watch(c, adapter.channels) }
        if (tab==1 && !Performance.light) choices[tr("Предпросмотр","Preview")] = { preview(c,true) }
        choices[tr("Номер на пульте","Remote number")] = { assignNumber(c) }
        choices[tr("Буфер этого канала","Channel buffer")] = { channelBuffer(c) }
        choices[tr("Программа канала", "Channel guide")] = { programmes(c) }
        choices[if (c.id in favorites) tr("Убрать из избранного", "Remove from favourites") else tr("В избранное", "Add to favourites")] = { toggleFavorite(c) }
        choices[tr("В подборку…", "Add to list…")] = { collections(c) }
        if (tab == 3 && (mine.isEmpty() || mine.startsWith("list:"))) {
            val name = mine.removePrefix("list:")
            val ids = if (mine.isEmpty()) (ordered + favorites).distinct().filter { it in favorites } else library.ids(name)
            val index = ids.indexOf(c.id)
            fun replace(values: List<String>) {
                if (mine.isEmpty()) { ordered = values; library.store("order", values) }
                else library.save(name, values)
                render(false)
                grid.setSelection(adapter.channels.indexOfFirst { it.id == c.id }.coerceAtLeast(0))
            }
            if (index > 0) choices[tr("Переместить выше", "Move up")] = { replace(orderedIds(ids, c.id, index - 1)) }
            if (index >= 0 && index < ids.lastIndex) choices[tr("Переместить ниже", "Move down")] = { replace(orderedIds(ids, c.id, index + 1)) }
            if (mine.isNotEmpty()) choices[tr("Убрать из подборки", "Remove from list")] = { replace(ids - c.id) }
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
                message(if (remove) tr("Убрано из подборки «$name»", "Removed from “$name”") else tr("Добавлено в «$name»", "Added to “$name”"))
            }
            render(c == null)
        }
        val labels = names.map { name ->
            val ids = library.ids(name)
            (if (c != null && c.id in ids) "✓  " else "") + name + "   ·   " + ids.size
        }
        choose(if (c == null) tr("Мои подборки", "My lists") else tr("Добавить или убрать", "Add or remove"), listOf(tr("＋  Новая подборка", "＋  New list")) + labels) { index ->
            if (index > 0) select(names[index-1])
            else {
                val field = input(tr("Название подборки", "List name")) {}.apply {
                    filters = arrayOf(android.text.InputFilter.LengthFilter(32))
                    imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                }
                val box = AlertDialog.Builder(this).setTitle(tr("Новая подборка", "New list")).setView(field)
                    .setPositiveButton(tr("Создать", "Create"), null).setNegativeButton(tr("Отмена", "Cancel"), null).show()
                dialog = box
                val ok = box.getButton(AlertDialog.BUTTON_POSITIVE)
                ok.setOnClickListener {
                    val value = field.text.toString().trim()
                    if (value.isBlank()) field.error = tr("Введите название", "Enter a name")
                    else if (names.any { it.equals(value, true) }) field.error = tr("Такая подборка уже есть", "This list already exists")
                    else { box.dismiss(); select(value) }
                }
                field.setOnEditorActionListener { _, _, _ -> ok.performClick(); true }
                field.requestFocus()
            }
        }
    }

    private fun deleteList() {
        val name = mine.removePrefix("list:")
        dialog = AlertDialog.Builder(this).setTitle(tr("Удалить подборку «$name»?", "Delete “$name”?"))
            .setNegativeButton(tr("Нет", "No"), null).setPositiveButton(tr("Удалить", "Delete")) { _, _ ->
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
        if (playerVisible && screen.player.channel?.id == c.id) screen.liked(c.id in favorites)
        if (!isPlayingFull) render(false)
    }

    private fun watch(c: Channel, list: List<Channel>) {
        if (c.restricted != adultSection) return
        activeTimeline?.dismiss()
        cancelPreview(false)
        keyboard(false)
        fun open() {
            if (!active || adultSection != c.restricted || byId[c.id]?.restricted != c.restricted) return
            playbackList = list.filter { it.restricted == adultSection }.takeIf { c in it } ?: listOf(c)
            if (miniVisible) { screen.compact(false); reserveMini() }
            home.appear(false)
            screen.play(c, c.id in favorites)
            main.removeCallbacks(watchGuide)
            if (!c.restricted) main.postDelayed(watchGuide,1800)
        }
        if (!c.restricted) open() else {
            if (playerVisible) backToGrid()
            val hash = prefs.getString("hash", null) ?: return
            enterPin(null, hash, tr("Открыть канал 18+", "Open 18+ channel")) { open() }
        }
    }

    private fun similar() {
        val c = screen.player.channel ?: return
        if (adultSection || c.restricted) return
        related(c)
    }

    private fun related(c: Channel) {
        if (tour != null) { backToGrid(); return }
        if (playerVisible) backToGrid()
        if (searching) hideSearch()
        filters = Filters(country = c.country, genres = c.genres.toSet(), onlineOnly = true)
        setTab(1)
        checkGroup(false)
    }

    private fun startTour() {
        if (adultSection || tab != 1 || channels.isEmpty()) return
        if (miniVisible) backToGrid()
        tourPosition = if (grid.selectedItemPosition >= 0) grid.selectedItemPosition else grid.firstVisiblePosition
        tourOffset = (grid.selectedView ?: grid.getChildAt(0))?.top ?: 0
        tourSkips = 0
        val trip = screen.player.journey
        val visited = trip.countries
        tour = WorldTour(if (trip.unseen) channels.filter { it.country !in visited } else channels)
        nextCountry()
    }

    private fun nextCountry() {
        val trip = screen.player.journey
        if (trip.unseen && tour != null) {
            val visited = trip.countries
            if (screen.player.channel?.country in visited) tour = WorldTour(channels.filter { it.country !in visited })
        }
        val pick = tour?.draw(health::signal)
        if (pick == null) {
            message(tr("Пока нет доступных эфиров", "No streams available right now"))
            if (playerVisible) backToGrid() else tour = null
            return
        }
        screen.touring = true
        watch(pick, listOf(pick))
    }

    private fun skipFailedTour(): Boolean {
        if (tour == null || !active || screen.player.manualIndex != null || tourSkips >= 2) return false
        tourSkips++
        val current = screen.player.channel
        main.post {
            if (tour != null && active && isPlayingFull && current === screen.player.channel) nextCountry()
        }
        return true
    }

    private fun zap(direction: Int) {
        if (tour != null) { tourSkips = 0; nextCountry(); return }
        val list = if (filters.onlineOnly && !adultSection && tab == 1 && !searching && subset == null &&
            playbackList.size < 2) {
            (playbackList + scope(filters).filter(::good)).distinctBy { it.id }
        } else playbackList
        if (list.size < 2) {
            message(tr("В этом списке один канал", "Only one channel in this list"))
            return
        }
        val current = list.indexOfFirst { it.id == screen.player.channel?.id }
        watch(list[(current + direction + list.size) % list.size], list)
    }

    private fun backToGrid() {
        val id = screen.player.channel?.id
        val mini = miniVisible
        cancelPreview(false)
        val wasTour = tour != null
        tour = null
        screen.touring = false
        screen.hide()
        home.appear(true)
        reserveMini()
        pending?.let { catalog = it; pending = null; readPersonalGuide(channels) }
        render(false)
        if (wasTour) {
            if (adapter.count > 0) grid.setSelectionFromTop(tourPosition.coerceIn(0,adapter.count - 1),tourOffset)
            if (active && tv) channelPanel.focus(ChannelTool.TOUR)
            return
        }
        if (active && (!mini || tv) && channelView!=2) {
            focusContent()
            if (tab != 0 && !mini) grid.setSelection(adapter.channels.indexOfFirst { it.id == id }.coerceAtLeast(0))
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isPlayingFull) screen.touch(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!adultSection && !searching && event.keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 &&
            (isPlayingFull || tv) && currentFocus !is EditText) {
            if (event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0) {
                main.removeCallbacks(dial)
                digits=(digits+(event.keyCode-KeyEvent.KEYCODE_0)).takeLast(3)
                message(digits)
                main.postDelayed(dial,if(digits.length==3) 0L else 1200L)
            }
            return true
        }
        if (isPlayingFull && screen.key(event)) return true
        if (tv && !isPlayingFull && event.action == KeyEvent.ACTION_DOWN) {
            if (channelPanel.isShown) {
                if (event.keyCode == KeyEvent.KEYCODE_MENU) return channelPanel.openMenu()
                // A bottom panel must be reachable without scrolling through the entire catalog.
                if (channelPanel.layout.bottom && event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                    (empty.hasFocus() || grid.hasFocus() && grid.selectedItemPosition < grid.numColumns)) {
                    channelPanel.focusFirst()
                    return true
                }
                if (channelPanel.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_UP && channelPanel.layout.bottom) {
                    focusContent()
                    return true
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && miniVisible && grid.hasFocus()) {
                return screen.focusMini()
            }
            if (navigation.visibility == View.VISIBLE && !navigation.hasFocus() &&
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                val firstColumn = grid.hasFocus() && grid.selectedItemPosition % grid.numColumns.coerceAtLeast(1) == 0
                val atEdge = currentFocus == homePage.first || currentFocus == location ||
                    currentFocus == empty || channelPanel.atStart(currentFocus) || currentFocus == options.getChildAt(0)
                if (atEdge || firstColumn) return sections[tab].requestFocus()
            }
        }
        if (!isPlayingFull && !adultSection && event.keyCode == KeyEvent.KEYCODE_SEARCH) {
            if (event.action == KeyEvent.ACTION_DOWN && !searching) showSearch(true)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Legacy Android TV navigation")
    override fun onBackPressed() {
        when {
            isPlayingFull -> backToGrid()
            searching -> showSearch(false)
            adultSection -> relock()
            tv && channelPanel.hasFocus() -> focusContent()
            miniVisible -> backToGrid()
            subset != null -> setTab(1)
            tab != 0 -> setTab(0)
            else -> finish()
        }
    }

    private fun choose(label: String, entries: List<String>, current: Int = -1, select: (Int) -> Unit) {
        val builder = AlertDialog.Builder(this).setTitle(label).setNegativeButton(tr("Отмена", "Cancel"), null)
        if (current >= 0) builder.setSingleChoiceItems(entries.toTypedArray(), current) { d, i ->
            d.dismiss()
            select(i)
        } else builder.setItems(entries.toTypedArray()) { _, i -> select(i) }
        dialog = builder.show().also { prompt ->
            if (tv && current in entries.indices) prompt.listView.post {
                if (prompt.isShowing) prompt.listView.setSelection(current)
            }
        }
    }

    private var digits=""
    private val dial=Runnable {
        val key=digits
        digits=""
        val c=byId[prefs.getString("dial."+key,null)]
        if (active && !adultSection && c!=null && !c.restricted)
            watch(c,scope(filters).takeIf { c in it } ?: listOf(c))
        else if (active) message(tr("Номер не назначен","Number not assigned"))
    }

    private fun numbers() {
        val items=(1..999).mapNotNull { n -> byId[prefs.getString("dial."+n,null)]?.takeUnless { it.restricted }?.let { n to it } }
        if (items.isEmpty()) { message(tr("Удерживайте OK на канале и выберите «Номер на пульте»","Hold OK on a channel and choose Remote number"));return }
        choose(tr("Номера каналов","Channel numbers"),items.map { "${it.first}   ${it.second.name}" }) { assignNumber(items[it].second) }
    }
    private fun assignNumber(c:Channel) {
        if (c.restricted) return
        val old=(1..999).firstOrNull { prefs.getString("dial."+it,null)==c.id }
        val field=input("1 – 999") {}.apply {
            inputType=InputType.TYPE_CLASS_NUMBER
            filters=arrayOf(android.text.InputFilter.LengthFilter(3))
            setText(old?.toString().orEmpty())
        }
        fun save(number:Int?) {
            val edit=prefs.edit()
            if(old!=null) edit.remove("dial."+old)
            if(number!=null) edit.putString("dial."+number,c.id)
            edit.apply()
        }
        dialog=AlertDialog.Builder(this).setTitle(c.name).setView(field)
            .setPositiveButton("OK") {_,_->
                val n=field.text.toString().toIntOrNull()
                if(n==null || n !in 1..999) message("1 – 999")
                else if (n!=old && prefs.contains("dial."+n))
                    dialog=AlertDialog.Builder(this).setMessage(tr("Переназначить номер ","Reassign number ")+n+"?")
                        .setPositiveButton("OK") {_,_-> save(n) }.setNegativeButton(tr("Нет","No"),null).show()
                else save(n)
            }.setNegativeButton(tr("Отмена","Cancel"),null).setNeutralButton(tr("Убрать","Clear")) {_,_->save(null)}.show()
    }

    private fun channelBuffer(c: Channel) {
        if(c.restricted) return
        val key="buffer."+c.id
        choose(c.name,listOf(tr("Как в настройках","Use default"))+BufferMode.values().map { it.label },prefs.getInt(key,-1)+1) {
            prefs.edit().putInt(key,it-1).apply()
            message(tr("Применится при следующем запуске канала","Applies next time the channel starts"))
        }
    }

    private fun remote() {
        val keys = listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        val arrows = listOf("↑","↓","←","→")
        val entries = keys.mapIndexed { i, key -> arrows[i] + "    " + screen.remoteAction(key).title }
        choose(tr("Пульт · панель скрыта", "Remote · controls hidden"),entries + tr("Сбросить","Reset")) { i ->
            if (i == keys.size) {
                val edit = prefs.edit()
                keys.forEach { edit.remove("arrow.$it") }
                edit.apply()
                remote()
            } else {
                val key = keys[i]
                val actions = ArrowAction.values()
                choose(arrows[i], actions.map { it.title },screen.remoteAction(key).ordinal) {
                    prefs.edit().putString("arrow.$key",actions[it].name).apply()
                    remote()
                }
            }
        }
    }

    private fun language() {
        val codes = listOf("", "ru", "en")
        val current = codes.indexOf(prefs.getString("language",""))
        choose("Язык · Language", listOf(tr("Как в системе","System default"),"Русский","English"),current) {
            if (it != current) {
                prefs.edit().putString("language",codes[it]).apply()
                recreate()
            }
        }
    }

    private fun captionHistory() {
        if (adultSection || screen.player.channel?.restricted != false) return
        val log = screen.player.captions.log
        val stamp = java.text.SimpleDateFormat("HH:mm:ss",Lang.locale)
        val rows = log.rows
        if (rows.isEmpty()) return
        val labels = rows.map { line ->
            stamp.format(java.util.Date(line.time)) + "   " + line.original +
                if (line.translation.isBlank() || line.translation == line.original) "" else "\n" + line.translation
        }
        val view = ScrollView(this).apply {
            addView(line(true).apply {
                padding(19,12)
                for (value in labels) place(text(value,15,bright).apply {
                    isSingleLine = false
                    setLineSpacing(0f,1.14f)
                    padding(13,10)
                    isFocusable = true
                    background = states(panel)
                },MATCH,top=6)
            })
        }
        dialog = AlertDialog.Builder(this).setTitle(tr("История субтитров","Caption history"))
            .setView(view).setNegativeButton(tr("Закрыть","Close"),null)
            .setNeutralButton(tr("Очистить","Clear")) { _,_ -> log.clear() }.show()
    }

    private fun captions() {
        val cc = screen.player.captions
        val tracks = cc.available()
        val codes = listOf("", "ru","en","uk","de","fr","es","it","tr","pt","pl","ar","zh","ja","ko","hi")
        fun name(code: String, blank: String) = if (code.isBlank()) blank else
            java.util.Locale.forLanguageTag(code).getDisplayLanguage(Lang.locale).replaceFirstChar { it.titlecase(Lang.locale) }
        val off = tr("Выключено","Off")
        val auto = tr("Автоматически","Automatic")
        val language = tr("Язык дорожки","Track language")
        val translate = tr("Перевод и два языка","Translation and bilingual display")
        val menu = mutableListOf(tr("Показывать при наличии","Show when available") + " · " +
            if (cc.isEnabled) tr("Да","Yes") else tr("Нет","No"),tr("Оформление субтитров","Subtitle appearance"),
            language + " · " + name(cc.preferred,auto))
        menu += translate + " · " + name(cc.target,off)
        val title = when {
            cc.speaking -> tr("Голосовые субтитры","Voice captions")
            !playerVisible -> tr("Субтитры","Subtitles")
            tracks.isEmpty() -> tr("Субтитры · нет дорожек","Subtitles · no tracks")
            !cc.hasSignal -> tr("Дорожка есть · ждём текст","Track found · waiting for text")
            else -> tr("Субтитры · в эфире","Live subtitles")
        }
        menu += tr("Настроить распознавание","Speech settings")
        if (cc.log.available && !adultSection) menu += tr("История субтитров","Caption history")
        val labels = tracks.map { (if (it.selected && cc.isEnabled) "✓  " else "") + it.label }
        choose(title,menu + labels) { pos ->
            when {
                pos == 0 -> {
                    cc.select(!cc.isEnabled)
                    message(if (cc.isEnabled) tr("Субтитры появятся, когда канал передаст текст",
                        "Subtitles will appear when the channel sends captions") else tr("Субтитры выключены","Subtitles off"))
                }
                pos == 1 -> dialog = captionAppearance(cc,homePage.captionBackdrop(),tv)
                pos == 2 -> choose(language, codes.map { name(it,auto) }, codes.indexOf(cc.preferred)) { cc.preference(codes[it]) }
                pos == 3 -> settings(SettingsPage.SUBTITLES)
                pos == 4 -> settings(SettingsPage.SPEECH)
                pos < menu.size -> captionHistory()
                else -> cc.select(true, tracks[pos - menu.size])
            }
        }
    }

    private val settingsState = SettingsActivityState()
    private val releaseWorker = Executors.newSingleThreadExecutor()

    private fun openWeb(url: String) {
        try {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (_: Exception) {
            dialog = AlertDialog.Builder(this).setTitle("GitHub").setMessage(url)
                .setPositiveButton("OK",null).show()
        }
    }

    private fun checkVersion(manual: Boolean) {
        if (settingsState.update != null || requestedExport != null) return
        if (!manual && (!prefs.getBoolean("checkUpdates",true) ||
            System.currentTimeMillis() - prefs.getLong("lastCheck",0L) in 0L until 86400000L)) return
        settingsState.feedback = ""
        settingsState.update = TransferStatus(tr("Проверяем GitHub…","Checking GitHub…"))
        preferencesPanel?.refreshUpdates()
        releaseWorker.execute {
            val result = runCatching { Updates.checkLatest() }.getOrNull()
            main.post {
                if (isDestroyed) return@post
                settingsState.update = null
                if (result != null) {
                    settingsState.release = Updates.available(result.tag,result.sha)
                    val keep = settingsState.release
                    prefs.edit().putLong("lastCheck",System.currentTimeMillis())
                        .putString("update.tag",keep?.tag).putString("update.sha",keep?.sha).apply()
                }
                val status = when {
                    result == null -> tr("Не удалось проверить GitHub","Could not check GitHub")
                    settingsState.release != null -> tr("Доступна версия ","Update available · ") + result.tag
                    else -> tr("Новых версий нет","Up to date")
                }
                settingsState.feedback = status
                preferencesPanel?.refreshUpdates()
                if (active && !adultSection && result != null && settingsState.release != null &&
                    preferencesPanel?.isShowing != true)
                    message(status + tr(" · Настройки → Обновления"," · Settings → Updates"))
            }
        }
    }

    private var requestedExport: Release? = null

    private fun saveUpdate(release: Release) {
        if (settingsState.update != null || requestedExport != null) return
        val modern = android.os.Build.VERSION.SDK_INT >= 29
        val where = if (modern) tr("Файл появится в «Загрузках».","The file will appear in Downloads.")
            else tr("Выберите папку для файла.","Choose where to save the file.")
        dialog = AlertDialog.Builder(this).setTitle(Updates.fileName(release))
            .setMessage(tr("Скачать универсальный APK с GitHub? Проверим версию, подпись и контрольную сумму. ",
                "Download the universal APK from GitHub? Efirno will verify the version, signature and checksum. ")+
                where+tr(" Установку вы запускаете сами. Если Android предупредит об угрозе, отмените установку.",
                    " You decide whether to install it. Cancel if Android warns of a threat."))
            .setNegativeButton(tr("Отмена","Cancel"),null)
            .setPositiveButton(tr("Скачать","Download")) { _,_ ->
                if (modern) downloadApk(release,null)
                else try {
                    requestedExport = release
                    val save = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                        .setType("application/vnd.android.package-archive")
                        .putExtra(android.content.Intent.EXTRA_TITLE, Updates.fileName(release))
                    startActivityForResult(save,348)
                } catch (_: Exception) {
                    requestedExport = null
                    message(tr("Нет системного выбора папки. Откройте «Все версии на GitHub».",
                        "No document picker is available. See All releases on GitHub."))
                }
            }.show()
    }

    private fun downloadApk(release: Release, destination: android.net.Uri?) {
        if (settingsState.update != null || release != settingsState.release) return
        settingsState.feedback = ""
        settingsState.preparingApk = true
        settingsState.update = TransferStatus(tr("Сверяем выпуск с GitHub…","Checking the release on GitHub…"))
        preferencesPanel?.refreshUpdates()
        releaseWorker.execute {
            val result = runCatching {
                Updates.save(applicationContext,release,destination) { progress ->
                    main.post {
                        if (!isDestroyed) {
                            settingsState.update = progress
                            preferencesPanel?.redrawProgress()
                        }
                    }
                }
            }
            main.post {
                if (isDestroyed) return@post
                settingsState.update = null
                settingsState.preparingApk = false
                settingsState.feedback = result.fold({
                    if (destination == null) tr("APK сохранён в «Загрузках»","APK saved in Downloads")
                    else tr("APK сохранён в выбранной папке","APK saved in your chosen folder")
                }, { failure ->
                    settingsState.release = null
                    prefs.edit().remove("update.tag").remove("update.sha").remove("lastCheck").apply()
                    tr("Загрузка отменена · ","Download stopped · ") + transferReason(failure)
                })
                preferencesPanel?.refreshUpdates()
                if (active && !adultSection && preferencesPanel?.showingUpdates != true) message(settingsState.feedback)
            }
        }
    }

    private fun settings(page: SettingsPage? = null, region: String = guideCountry()) {
        if (preferencesPanel?.isShowing == true && page != null) {
            preferencesPanel?.openPage(page)
            return
        }
        preferencesPanel?.dismiss()
        val initialAccent = Appearance.selected
        val initialStyle = Performance.style
        val sheet = SettingsPanel(this,tv,screen.player,translation,region,{ openSetting(it,region) },settingsState,::pickSpeechZip,{
            val changed = initialAccent != Appearance.selected || initialStyle != Performance.style
            if (changed && !isDestroyed) refreshHomeAppearance()
            if (active && !isPlayingFull && !isDestroyed && programmeSheet == null && preferencesPanel?.isShowing != true) {
                if (!changed) render(false)
                queueChecks()
            }
        },{
            guideReport(channels,schedule,region,System.currentTimeMillis(),prefs.getString("guide.from.$region","").orEmpty(),
                translation.target,Languages.shared.installed)
        }) {
            if (translation.target.isNotEmpty()) translateGuide()
            if (screen.player.captions.target.isNotEmpty() && playerVisible) screen.player.captions.refreshTranslation()
        }
        preferencesPanel = sheet
        sheet.show()
        if (page != null) sheet.openPage(page)
    }

    private fun openSetting(option: Option, region: String = guideCountry()) {
        val cc = screen.player.captions
        when(option) {
            Option.CARD_SIZE -> chooseChannelLayout(cardsOnly = true)
            Option.PANEL -> customizePanel()
            Option.COUNTRY -> picker().location()
            Option.QUALITY -> quality()
            Option.CATALOG -> refresh(true)
            Option.HEALTH -> tvHealth()
            Option.CHECK -> checkMenu()
            Option.DIRECT -> refresh(true,true)
            Option.M3U -> pickFile(false)
            Option.XML -> pickFile(true)
            Option.REMOVE_FILES -> importFile(null,false)
            Option.RESET_STATS -> {
                reception.reset()
                getSharedPreferences("successfulSources",0).edit().clear().apply()
                message(tr("Статистика очищена","History cleared"))
            }
            Option.NUMBERS -> numbers()
            Option.APPEARANCE -> {
                logos.trim()
                home.setBackgroundColor(ink)
                homePage.invalidateStyle()
                playbackScreen?.refreshAppearance()
                if (Performance.light && playbackScreen?.player?.previewing == true) backToGrid()
            }
            Option.SIGNAL -> signalDialog()
            Option.GUIDE -> loadGuide(true,country=region)
            Option.REMOTE -> remote()
            Option.CAPTIONS -> captions()
            Option.HISTORY -> captionHistory()
            Option.LANGUAGE -> language()
            Option.UPDATES -> checkVersion(true)
            Option.DOWNLOAD -> settingsState.release?.let {
                if (BuildConfig.APPLICATION_ID.endsWith(".debug")) openWeb(Updates.HOME + "/releases/tag/" + it.tag)
                else saveUpdate(it)
            }
            Option.RELEASES -> openWeb(Updates.HOME + "/releases")
            Option.GITHUB -> openWeb(Updates.HOME)
            Option.VERSION -> parental()
            Option.LOOK -> dialog = captionAppearance(cc,homePage.captionBackdrop(),tv)
            Option.DIAGNOSE -> dialog = AlertDialog.Builder(this)
                .setTitle(tr("Диагностика эфира","Stream diagnostics")).setMessage(screen.player.diagnostics())
                .setPositiveButton("OK",null).show()
            Option.GUIDE_FROM,Option.GUIDE_TO -> {
                val country = region
                val from = option == Option.GUIDE_FROM
                val key = if (from) "guide.from.$country" else "guide.to"
                val current = if (from) prefs.getString(key,"") else translation.target
                val codes = listOf("") + Languages.codes
                val labels = codes.map { code ->
                    if (code.isBlank()) {
                        if (from) tr("Авто","Auto") + " · " + languageName(listingLanguage(country)) else tr("Выключено","Off")
                    } else languageName(code) + if (code in Languages.shared.installed) "  ✓" else ""
                }
                choose(if (from) tr("Язык программы","Guide language") else tr("Язык перевода","Translation language"),
                    labels,codes.indexOf(current)) { i ->
                    prefs.edit().putString(key,codes[i]).apply()
                    translateGuide()
                    if (!isPlayingFull) render(false)
                }
            }
            Option.HELP -> dialog = AlertDialog.Builder(this).setTitle(tr("Эфирно  ·  ${BuildConfig.VERSION_NAME}", "Efirno  ·  ${BuildConfig.VERSION_NAME}"))
                    .setMessage(tr("OK — открыть канал. Удерживайте OK, чтобы открыть меню канала. ", "Press OK to watch, hold OK for the channel menu. ") +
                        tr("Настройте стрелки в разделе «Пульт». OK показывает кнопки. CC появится с первой репликой. Нажмите для включения, удерживайте для настройки.\n\n", "Use the Remote menu to set arrow keys. Press OK to show controls. CC appears with the first caption. Press to toggle, hold for settings.\n\n") +
                        tr("Поиск по каналам и передачам на ближайшие сутки. В «Программе» выберите время и канал, чтобы включить напоминание. Смахните видео влево или вправо для смены канала.\n\nИсточники — iptv-org, Free-TV, Nexonic, FreeCastHub, Kodinerds, EPG.today, EPGX, Open-EPG, EPGShare и Wanwei. Доступность, качество и реклама в эфире зависят от вещателя. ", "Search channels and programmes for the next 24 hours. Choose a time and channel in Guide to set a reminder. Swipe to change channels.\n\nSources include iptv-org, Free-TV, Nexonic, FreeCastHub, Kodinerds, EPG.today, EPGX, Open-EPG, EPGShare and Wanwei. Quality and advertising depend on the broadcaster. ") +
                        tr("Часть каналов работает только в отдельных странах или по расписанию.", "Some channels have location or schedule restrictions."))
                    .setPositiveButton(tr("Закрыть", "Close"), null).show()
        }
    }

    private fun quality() {
        val caps = listOf(0, 1080, 720, 480)
        choose(tr("Качество видео", "Video quality"), listOf(tr("Авто · по скорости сети", "Auto · based on bandwidth"), tr("До 1080p", "Up to 1080p"), tr("До 720p", "Up to 720p"), tr("До 480p", "Up to 480p")),
            caps.indexOf(screen.player.limit)) {
            screen.player.setQuality(caps[it])
            screen.updateButtons()
        }
    }

    private fun chooseSource() {
        val c = screen.player.channel ?: return
        val options = sourceOptions(c.sources,health::signal)
        val audio=screen.player.audioOptions()
        val more=mutableListOf<Pair<String,() -> Unit>>()
        more += tr("Диагностика эфира","Stream diagnostics") to { openSetting(Option.DIAGNOSE) }
        if (!c.restricted) {
            more += tr("Буфер этого канала","Channel buffer") to { channelBuffer(c) }
            if (audio.isNotEmpty()) more += tr("Язык аудио","Audio language") to {
                choose(tr("Язык аудио","Audio language"),listOf(tr("Авто","Auto"))+audio.map { languageName(it) }) { j ->
                    screen.player.audioPreference(audio.getOrNull(j-1).orEmpty())
                }
            }
        }
        dialog = sourcePicker(options,screen.player.index,screen.player.manualIndex == null,more) { index ->
            if (playerVisible && screen.player.channel == c && (!c.restricted || adultSection))
                screen.play(c, c.id in favorites, index)
        }
    }

    private fun message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    private fun parental() {
        val saved = prefs.getString("hash", null)
        if (saved == null) {
            dialog = AlertDialog.Builder(this).setTitle(tr("Доступ для взрослых", "Adult access"))
                .setMessage(tr("Только для совершеннолетних. Задайте PIN из 4–8 цифр. Код потребуется перед каждым открытием канала 18+.", "Adults only. Set a 4–8 digit PIN. Each 18+ channel requires a PIN to play."))
                .setNegativeButton(tr("Отмена", "Cancel"), null)
                .setPositiveButton(tr("Задать PIN", "Set PIN")) { _, _ ->
                    enterPin(null, null) { parental() }
                }.show()
            return
        }
        choose(tr("Доступ для взрослых", "Adult access"), listOf(
            if (adultSection) tr("Закрыть раздел 18+", "Lock 18+ section") else tr("Открыть каналы 18+", "Open 18+ channels"), tr("Изменить PIN", "Change PIN"))) {
            if (it == 1) {
                enterPin(null, saved, tr("Текущий PIN", "Current PIN")) {
                    enterPin(null, null) { message(tr("PIN изменён", "PIN changed")) }
                }
            } else if (adultSection) relock() else {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (playerVisible) backToGrid()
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
            message(tr("Попробуйте снова через минуту", "Try again in one minute"))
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
            first != null -> tr("Повторите PIN", "Repeat PIN")
            else -> tr("Новый PIN · 4–8 цифр", "New PIN · 4–8 digits")
        }
        val prompt = AlertDialog.Builder(this).setTitle(label).setView(field)
            .setNegativeButton(tr("Отмена", "Cancel"), null).setPositiveButton(tr("Далее", "Next"), null).create()
        prompt.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        prompt.show()
        dialog = prompt
        val ok = prompt.getButton(AlertDialog.BUTTON_POSITIVE)
        field.setOnEditorActionListener { _, _, _ -> ok.performClick(); true }
        ok.setOnClickListener {
            if (!ok.isEnabled) return@setOnClickListener
            val pin = field.text.toString()
            if (!Pin.valid(pin)) { field.error = tr("Нужно 4–8 цифр", "Enter 4–8 digits"); return@setOnClickListener }
            if (saved == null && first == null) {
                prompt.dismiss()
                enterPin(pin, null, success = success)
                return@setOnClickListener
            }
            if (first != null && pin != first) { field.error = tr("PIN не совпадает", "PINs do not match"); return@setOnClickListener }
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
                        message(tr("Неверный PIN", "Wrong PIN"))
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
        if (searching) showSearch(false)
        render()
    }

    override fun onStart() {
        super.onStart()
        active = true
        Performance.configure(this)
        logos.trim()
        reception.updateNetwork()
        lastUnmetered = autoCheck()
        if (android.os.Build.VERSION.SDK_INT >= 24) runCatching {
            connectivity?.registerDefaultNetworkCallback(networkEvents)
        }
        translation.inBackground = false
        if (!BuildConfig.APPLICATION_ID.endsWith(".debug")) checkVersion(false)
        launchChannel()
        main.postDelayed(tick, 30000L)
        if (channels.isNotEmpty()) { render(false); queueChecks();if(repository.due() && !refreshing) refresh(false) }
        if (!adultSection) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun onStop() {
        active = false
        if (android.os.Build.VERSION.SDK_INT >= 24) runCatching {
            connectivity?.unregisterNetworkCallback(networkEvents)
        }
        main.removeCallbacks(refreshConnection)
        main.removeCallbacks(dial); digits=""
        translation.inBackground = true
        main.removeCallbacks(tick)
        main.removeCallbacks(watchGuide)
        main.removeCallbacks(checkVisible)
        checkingAutomatically = false
        health.stopChecks()
        session++
        preferencesPanel?.dismiss()
        dialog?.dismiss()
        activeTimeline?.dismiss()
        if (playerVisible) backToGrid()
        relock()
        super.onStop()
    }

    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if (level>=10) {
            Performance.pressure=true
            logos.trim()
            homePage.invalidateStyle()
            if (playbackScreen?.player?.previewing == true) backToGrid()
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        epgWorker.shutdownNow()
        releaseWorker.shutdownNow()
        logos.close()
        health.close()
        Languages.shared.ready = null
        translation.close()
        playbackScreen?.player?.close()
        super.onDestroy()
    }
}

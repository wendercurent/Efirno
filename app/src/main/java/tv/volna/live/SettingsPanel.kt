package tv.volna.live

import android.app.Dialog
import android.graphics.*
import android.content.res.ColorStateList
import android.os.Build
import android.view.*
import android.widget.*
import androidx.media3.common.util.UnstableApi

internal enum class Option {
    CARD_SIZE, PANEL, COUNTRY,
    QUALITY, CATALOG, SIGNAL, GUIDE, HELP, REMOTE, CAPTIONS, LANGUAGE, UPDATES, DOWNLOAD, RELEASES, GITHUB, VERSION,
    LOOK, GUIDE_FROM, GUIDE_TO, DIAGNOSE, HISTORY, CHECK, HEALTH, M3U, XML, REMOVE_FILES, DIRECT, RESET_STATS, NUMBERS, APPEARANCE
}

internal enum class SettingsPage(val parent: SettingsPage? = null) {
    GENERAL, DISPLAY, APPEARANCE, CHANNELS, SUBTITLES, UPDATES, ADVANCED,
    SIGNAL(CHANNELS), GUIDE(CHANNELS), TOUR(CHANNELS), PLAYLIST(CHANNELS),
    SPEECH(SUBTITLES), NETWORK(ADVANCED);

    val root get() = parent ?: this
    val title get() = when (this) {
        GENERAL -> tr("Основное","General")
        DISPLAY -> tr("Экран и пульт","Display and remote")
        APPEARANCE -> tr("Оформление","Appearance")
        CHANNELS -> tr("Каналы и гид","Channels and guide")
        SUBTITLES -> tr("Субтитры и речь","Captions and speech")
        UPDATES -> tr("Обновления","Updates")
        ADVANCED -> tr("Дополнительно","Advanced")
        SIGNAL -> tr("Проверка сигнала","Signal checks")
        GUIDE -> tr("Телепрограмма","TV guide")
        TOUR -> tr("Вокруг света","World tour")
        PLAYLIST -> tr("Личный плейлист","Personal playlist")
        SPEECH -> tr("Распознавание речи","Speech recognition")
        NETWORK -> tr("Сеть и загрузка видео","Network and buffering")
    }
}

internal class SettingsActivityState {
    var update: TransferStatus? = null
    var preparingApk = false
    var release: Release? = null
    var feedback = ""
    var catalogueBusy = false
    var catalogueFeedback = ""
    var guideTransfer: TransferStatus? = null
    var guideFeedback = ""
}

@UnstableApi
internal class SettingsPanel(private val a: MainActivity, tv: Boolean, private val player: Playback,
    private val guide: GuideTranslation, private val country: String, private val open: (Option) -> Unit,
    private val activityState: SettingsActivityState, private val pickZip: (SpeechModel) -> Unit,
    private val dismissed: () -> Unit,
    private val report: () -> GuideReport,
    private val refreshTranslation: () -> Unit) : Dialog(a, android.R.style.Theme_Material_NoActionBar) {
    private val prefs = a.getSharedPreferences("volna",0)
    private val cc = player.captions
    private val speech = SpeechModels.get(a)
    private val languages = Languages.shared
    private val trip = player.journey
    val wide = tv || a.resources.configuration.screenWidthDp >= 670
    private val compactTv = tv && a.compactTvControls()
    private val nav = a.line(true)
    private val body = a.line(true)
    private val viewport = ScrollView(a).apply { addView(body); isFocusable = false }
    private val rail = ScrollView(a).apply { addView(nav); isFocusable = false }
    private val heading = a.text("",if (wide) 24 else 22,bright,true)
    private val back = a.icon(R.drawable.ic_back,tr("Назад","Back"),panel) { goBack() }
    var section: SettingsPage? = if (wide) SettingsPage.GENERAL else null
        private set
    private var taps = 0
    private val tabs = listOf(
        Triple(SettingsPage.GENERAL,R.drawable.ic_home,tr("Язык, запуск и качество видео","Language, startup and video quality")),
        Triple(SettingsPage.DISPLAY,R.drawable.ic_remote,tr("Размер карточек, панель и кнопки","Card size, panel and controls")),
        Triple(SettingsPage.APPEARANCE,R.drawable.ic_palette,tr("Цвет интерфейса и фон","Accent colour and background")),
        Triple(SettingsPage.CHANNELS,R.drawable.ic_channels,tr("Страна, сигнал, программа и плейлисты","Country, signal, listings and playlists")),
        Triple(SettingsPage.SUBTITLES,R.drawable.ic_cc,tr("Показ, перевод и распознавание речи","Display, translation and recognition")),
        Triple(SettingsPage.UPDATES,R.drawable.ic_download,tr("Приложение, каналы и телегид","App, channels and TV guide")),
        Triple(SettingsPage.ADVANCED,R.drawable.ic_settings,tr("Производительность, сеть и диагностика","Performance, network and diagnostics"))
    )
    private val off get() = tr("Выкл","Off")
    private val on get() = tr("Вкл","On")
    private val meters = mutableListOf<() -> Unit>()
    fun redrawProgress() { meters.forEach { it() } }
    val showingUpdates get() = isShowing && section == SettingsPage.UPDATES
    fun refreshUpdates() { if (showingUpdates) populate() }
    private var lastIssue = ""
    private var allPacks = false
    fun refreshGuide(onlyIssue: Boolean = false) {
        if (isShowing && section == SettingsPage.GUIDE && (!onlyIssue || guide.issue != lastIssue)) populate()
    }
    private var focusTag: String? = null

    @Suppress("DEPRECATION")
    private fun drawBehindSystemBars() {
        window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            if (Build.VERSION.SDK_INT >= 30) setDecorFitsSystemWindows(false)
            else decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (Build.VERSION.SDK_INT >= 29) {
                isStatusBarContrastEnforced = false
                isNavigationBarContrastEnforced = false
            }
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
        }
    }

    private val frame = FrameLayout(a)

    init {
        drawBehindSystemBars()
        val layout = a.line(true).apply {
            gravity = Gravity.TOP
            val h = if (wide) 22 else 14
            padding(h,if(compactTv) 5 else 10)
            place(a.line().apply {
                place(back,a.dp(44),a.dp(44))
                place(heading,0,WRAP,1f,14)
                place(a.efirnoLogo(),a.dp(if (wide) 110 else 78),a.dp(34))
            },MATCH,top=if(compactTv) 0 else 4,bottom=if(compactTv) 5 else 12)
            place(a.line().apply {
                gravity = Gravity.TOP
                place(rail,if (wide) a.dp(225) else MATCH,MATCH)
                place(viewport,0,MATCH,1f,if(wide) 22 else 0)
            },MATCH,0,1f)
        }
        frame.apply {
            background = SettingsGlow()
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { _, insets ->
                setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
                insets
            }
            addView(layout,MATCH,MATCH)
        }
        setContentView(frame)
        buildNavigation()
        select(section)
        setOnShowListener {
            if (section == null || section == SettingsPage.GENERAL) nav.getChildAt(0).requestFocus()
            speech.changed = { if (section == SettingsPage.SPEECH) populate() }
            speech.progressChanged = ::redrawProgress
            languages.progressChanged = ::redrawProgress
            var previous = languages.installed
            languages.changed = {
                if (previous != languages.installed) refreshTranslation()
                previous = languages.installed
                if (section == SettingsPage.GUIDE || section == SettingsPage.SUBTITLES) populate()
            }
            languages.refresh()
        }
        setOnDismissListener {
            speech.changed = null
            languages.changed = null
            speech.progressChanged = null
            languages.progressChanged = null
            dismissed()
        }
    }

    private fun buildNavigation() {
        nav.removeAllViews()
        tabs.forEach { (page,icon,sub) ->
            val tile = button(page.title,if (wide) "" else sub,icon) {
                select(page)
                focusBody()
            }
            tile.setOnFocusChangeListener { _,focused -> if (wide && focused && section != page) select(page) }
            nav.place(tile,MATCH,top=4,bottom=3)
        }
    }

    fun revealModel(id: String) {
        if (section != SettingsPage.SPEECH) return
        val tile = body.findViewWithTag<View>(id) ?: return
        tile.requestFocus()
        viewport.post { if (section == SettingsPage.SPEECH) viewport.scrollTo(0,tile.top) }
    }

    fun openPage(page: SettingsPage) { select(page); focusBody() }
    private fun select(page: SettingsPage?, restore: String? = null) {
        section = page
        focusTag = restore
        heading.text = when {
            page == null -> tr("Настройки","Settings")
            !wide -> page.title
            page.parent != null -> page.parent.title + "   ›   " + page.title
            else -> tr("Настройки","Settings")
        }
        rail.visibility = if (wide || page == null) View.VISIBLE else View.GONE
        viewport.visibility = if (page != null) View.VISIBLE else View.GONE
        styleNavigation()
        viewport.scrollTo(0,0)
        populate()
    }

    private fun styleNavigation() {
        if (wide) for (i in tabs.indices) {
            val current = section?.root == tabs[i].first
            nav.getChildAt(i).apply {
                isSelected = current
                background = a.states(if (current) deep else 0,14)
            }
        }
    }

    private fun focusBody() {
        (focusTag?.let { body.findViewWithTag<View>(it) } ?: (0 until body.childCount).map { body.getChildAt(it) }
            .firstOrNull { it.isFocusable })?.requestFocus()
    }

    private fun goBack() {
        val page = section ?: return dismiss()
        if (page.parent != null) {
            select(page.parent,page.name)
            focusBody()
        } else if (!wide || viewport.hasFocus()) {
            if (!wide) select(null)
            nav.getChildAt(tabs.indexOfFirst { it.first == page }).requestFocus()
        } else dismiss()
    }

    @Deprecated("Legacy Android TV navigation")
    override fun onBackPressed() = goBack()
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (wide && event.action == KeyEvent.ACTION_DOWN) {
            if (rail.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { focusBody(); return true }
            if (viewport.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                goBack()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isShowing && section != null) populate()
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        a.text(value,size,color,bold).apply { isSingleLine = false; setLineSpacing(0f,1.08f) }

    private fun LinearLayout.meter(source: () -> TransferStatus?) {
        val status = label("",13,mint,true)
        val bar = ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(mint)
            progressBackgroundTintList = ColorStateList.valueOf(0xff30505e.toInt())
            indeterminateTintList = progressTintList
            max = 100
        }
        place(status,MATCH,top=6)
        place(bar,MATCH,a.dp(10),top=4)
        var previous: TransferStatus? = null
        fun render() {
            val value = source() ?: return
            if (previous == value) return
            previous = value
            status.text = value.text
            bar.isIndeterminate = value.percent == null
            value.percent?.let { bar.progress = it }
        }
        meters.add(::render)
        render()
    }

    private fun button(title: String, sub: String, icon: Int, progress: (() -> TransferStatus?)? = null,
                       warning: String = "", checked: Boolean? = null, click: () -> Unit) = a.line().apply {
        isFocusable = true
        minimumHeight = a.dp(if(compactTv) 42 else 50)
        padding(13,if(compactTv) 6 else 11)
        background = a.states(0xff182635.toInt(),14)
        if (icon != 0) place(ImageView(a).apply { setImageResource(icon); setColorFilter(mint) },a.dp(21),a.dp(21),right=12)
        val inline = wide && sub.isNotBlank() && progress == null && warning.isEmpty() &&
            sub.length <= 24 && title.length <= 32 && a.resources.configuration.screenWidthDp >= 850 &&
            a.resources.configuration.fontScale <= 1.15f
        place(a.line(true).apply {
            place(label(title,if (wide) 16 else 15,bright,true),MATCH)
            if (sub.isNotBlank() && !inline) place(label(sub,if (wide) 14 else 13,muted),MATCH,top=if(compactTv) 2 else 4)
            if (progress != null) meter(progress)
            if (warning.isNotEmpty()) place(label(warning,13,0xffffbc83.toInt()),MATCH,top=6)
        },0,WRAP,1f)
        if (inline) place(label(sub,15,muted),left=10)
        if (checked != null) {
            // One focus target for the whole row, including the visual indicator.
            contentDescription = title + " · " + if (checked) on else off
            place(android.widget.Switch(a).apply {
                isChecked = checked
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                thumbTintList = ColorStateList.valueOf(if(checked) mint else muted)
                trackTintList = ColorStateList.valueOf(if(checked) Appearance.tint(ink,48) else 0xff485666.toInt())
            },left=10)
        } else if (!wide || icon == 0) place(a.text("›",22,mint),left=8)
        setOnClickListener { click() }
    }

    private fun row(title: String, value: String = "", id: String = title,
                    progress: (() -> TransferStatus?)? = null, warning: String = "", checked: Boolean? = null, action: () -> Unit) {
        val tile = button(title,value,0,progress,warning,checked,action)
        tile.tag = id
        tile.setOnFocusChangeListener { _,focused -> if (focused) focusTag = id }
        body.place(tile,MATCH,top=if(compactTv) 3 else 5)
    }

    private fun note(msg: String, warning: Boolean = false) {
        if (msg.isNotBlank()) body.place(label(msg,13,if (warning) 0xffffbc83.toInt() else muted),MATCH,left=4,top=10,bottom=5)
    }

    private fun banner(title: String, sub: String) {
        body.place(a.line(true).apply {
            padding(16,if(compactTv) 7 else 14)
            background = SettingsGlow(a.dp(18).toFloat())
            place(label(title,if (wide && !compactTv) 21 else 18,mint,true),MATCH)
            place(label(sub,13,bright),MATCH,top=if(compactTv) 2 else 6)
        },MATCH,bottom=4)
    }

    private fun toggle(key: String, title: String, default: Boolean, action: () -> Unit = {}) {
        val value = prefs.getBoolean(key,default)
        row(title,checked=value) { prefs.edit().putBoolean(key,!value).apply(); action(); populate() }
    }

    private fun choose(title: String, entries: List<String>, index: Int, pick: (Int) -> Unit) {
        android.app.AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(entries.toTypedArray(),index) { d,i ->
            d.dismiss()
            pick(i)
            populate()
        }.setNegativeButton(tr("Отмена","Cancel"),null).show()
    }

    private fun confirm(title: String, text: String, ok: String, action: () -> Unit) {
        android.app.AlertDialog.Builder(a).setTitle(title).setMessage(text)
            .setNegativeButton(tr("Отмена","Cancel"),null)
            .setPositiveButton(ok) { _,_ -> action(); populate() }.show()
    }

    private fun link(page: SettingsPage, summary: String = "") {
        row(page.title,summary,page.name) { openPage(page) }
    }

    private fun group(title: String) {
        body.place(label(title,17,mint,true),MATCH,left=4,top=if (body.childCount == 0) 5 else 13,bottom=6)
    }

    private fun populate() {
        val page = section ?: return
        val focused = body.hasFocus()
        val selected = focusTag
        val before = viewport.scrollY
        body.removeAllViews()
        meters.clear()
        if (wide && page.parent == null) group(page.title)
        when (page) {
            SettingsPage.GENERAL -> {
                row("Язык · Language",languageName(Lang.locale.language)) { open(Option.LANGUAGE) }
                row(tr("Качество видео","Video quality"),if (player.limit == 0) tr("Авто","Auto") else "${player.limit}p") { open(Option.QUALITY) }
                val startup=tr("При запуске","When the app opens")
                val screens=listOf(tr("Главная","Home"),tr("Последний канал","Last channel"))
                val initial=if (prefs.getBoolean("simple",false)) 1 else 0
                row(startup,screens[initial]) {
                    choose(startup,screens,initial) { prefs.edit().putBoolean("simple",it==1).apply() }
                }
                toggle("remember",tr("Помнить качество и субтитры по каналам","Remember quality and subtitles per channel"),true) {
                    cc.forChannel(player.channel); cc.refreshVoice()
                }
                toggle("assist",tr("Восстанавливать эфир после сбоев","Recover automatically after interruptions"),true)
                row(tr("Как пользоваться Эфирно","Using Efirno"),tr("Управление и источники","Controls and sources")) { open(Option.HELP) }
            }
            SettingsPage.DISPLAY -> {
                val size = CardSize.saved(prefs.getString(CardSize.KEY,null))
                row(tr("Размер карточек","Card size"),cardSizeLabel(size,a.availableCardWidth(),a.resources.configuration.fontScale)) {
                    open(Option.CARD_SIZE)
                }
                row(tr("Панель каналов","Channel panel"),tr("Кнопки и расположение","Buttons and position")) { open(Option.PANEL) }
                row(tr("Пульт","Remote control"),tr("Стрелки в плеере","Playback arrow keys")) { open(Option.REMOTE) }
                toggle("preview.auto",tr("Предпросмотр при выборе пультом","Preview on remote focus"),false)
                note(tr("В режиме «Обзор» видео без звука появится через 1,5 с. Работает только в безлимитной сети.",
                    "In Browse, muted previews start after 1.5 s on unmetered connections only."))
            }
            SettingsPage.APPEARANCE -> appearance()
            SettingsPage.CHANNELS -> {
                row(tr("Страна и регион","Country and region"),a.channelRegionLabel()) {
                    dismiss()
                    open(Option.COUNTRY)
                }
                val auto = if (prefs.getBoolean("probe.visible",false)) on else off
                link(SettingsPage.SIGNAL,tr("Автопроверка · ","Auto-check · ") + auto)
                link(SettingsPage.GUIDE,tr("Расписание и перевод","Listings and translation"))
                row(tr("Номера каналов","Channel numbers"),tr("Через меню канала","From the channel menu")) { open(Option.NUMBERS) }
                link(SettingsPage.PLAYLIST,tr("Свои каналы и телегид","Your channels and guide"))
                link(SettingsPage.TOUR,tr("Карта и история","Map and history"))
            }
            SettingsPage.SIGNAL -> {
                toggle("probe.visible",tr("Автопроверка видимых каналов","Check visible channels automatically"),false) {
                    a.probePreferenceChanged()
                }
                note(autoCheckNotice())
                row(tr("Проверить мои каналы","Check my channels"),
                    tr("Выберите каналы для проверки сигнала или видео","Choose channels to test for a signal or video")) { dismiss();open(Option.CHECK) }
                row(tr("Что означают отметки сигнала?","What do signal labels mean?")) { dismiss(); open(Option.SIGNAL) }
                row(tr("Статистика избранных каналов","Favourite channel statistics"),player.reception.networkLabel()) { open(Option.HEALTH) }
            }
            SettingsPage.PLAYLIST -> {
                row(tr("Открыть свой плейлист M3U","Open local M3U playlist"),tr("Заменяет личный список и его телегид","Replaces the personal list and its guide")) { dismiss();open(Option.M3U) }
                row(tr("Открыть свой телегид XMLTV","Open local XMLTV guide"),tr("XML или XML.GZ · для личного списка","XML or XML.GZ · personal list")) { dismiss();open(Option.XML) }
                row(tr("Удалить личный список","Remove personal list")) {
                    confirm(tr("Удалить плейлист?","Remove playlist?"),tr("Скопированные в приложение каналы и программа будут удалены.","This removes imported channels and listings."),tr("Удалить","Remove")) { dismiss(); open(Option.REMOVE_FILES) }
                }
            }
            SettingsPage.SUBTITLES -> subtitles()
            SettingsPage.SPEECH -> recognition()
            SettingsPage.GUIDE -> translation()
            SettingsPage.TOUR -> journey()
            SettingsPage.ADVANCED -> {
                val levels=listOf(tr("Автоматически","Automatic"),tr("Экономный","Light"),tr("Сбалансированный","Balanced"),tr("Максимальный","Full"))
                val codes=listOf("auto","light","balanced","full")
                val power=codes.indexOf(prefs.getString("power","auto")).coerceAtLeast(0)
                val performance=tr("Производительность","Performance")
                row(performance,levels[power]+"  ·  "+Performance.mb+" MB  ·  "+Performance.cores+tr(" ядер"," cores")) {
                    choose(performance,levels,power) {
                        prefs.edit().putString("power",codes[it]).apply()
                        Performance.configure(a)
                        open(Option.APPEARANCE)
                    }
                }
                note(tr("Рекомендуем режим «","Recommended mode · ")+levels[Performance.recommendation().ordinal+1]+
                    tr("». Экономный режим сокращает фоновые проверки и отключает предпросмотр и постеры. Качество эфира сохраняется.",
                    ". Light reduces checks and disables preview and posters. Stream quality is unchanged."))
                link(SettingsPage.NETWORK,tr("Буфер видео и диагностика","Buffer and diagnostics"))
                group(tr("Восстановление","Recovery"))
                row(tr("Собрать из исходных списков","Rebuild from source lists"),tr("Если GitHub недоступен · большой объём данных","Fallback · large download")) {
                    confirm(tr("Обновить напрямую?","Update directly?"),tr("Получить исходные списки от поставщиков без подписи Эфирно?","Download provider lists without the Efirno signature?"),tr("Обновить","Refresh")) { open(Option.DIRECT) }
                }
                row(tr("Сбросить статистику эфира","Clear reception history")) {
                    confirm(tr("Очистить историю качества?","Clear playback statistics?"),tr("Сбросит подборку «Работает у меня» и отметки CC.","Resets Works for me and CC observations."),tr("Очистить","Clear")) { open(Option.RESET_STATS) }
                }
            }
            SettingsPage.NETWORK -> {
                val mode = tr("Запас видео при загрузке","Video buffer")
                val smart = tr("Авто · с учётом сбоев и сети","Auto · based on interruptions and network type")
                row(mode,if (player.smart) smart else player.bufferMode.label) {
                    choose(mode,listOf(tr("Быстрый · меньше ожидания","Fast · shorter wait"),
                        tr("Сбалансированный","Balanced"),tr("Стабильный · запас до 15 с от эфира","Stable · target 15 s behind live"),smart),
                        if (player.smart) 3 else player.bufferMode.ordinal) {
                        prefs.edit().putBoolean("buffer.smart",it==3).putInt("buffer",if (it==3) 1 else it).apply()
                    }
                }
                if (player.smart) note(tr("Быстрый старт на проверенном источнике. После сбоев увеличиваем запас при подключении и дольше держим сниженное качество.",
                    "Quick start for reliable sources. After stalls, allow more buffer on connection and keep a lower resolution for longer."))
                if (android.os.Build.VERSION.SDK_INT >= 34) toggle("http.modern",tr("HTTP/2 и HTTP/3 при поддержке","HTTP/2 and HTTP/3 when supported"),true)
                note(tr("Настройки сети действуют со следующего подключения. Запас зависит от вещателя.",
                    "Network settings apply on the next connection. The buffer depends on the broadcaster."))
                row(tr("Диагностика эфира","Stream diagnostics")) { open(Option.DIAGNOSE) }
            }
            SettingsPage.UPDATES -> {
                updates()
                group(tr("Эфир и телегид","Channels and TV guide"))
                val info = if (activityState.catalogueBusy) tr("Обновляем каталог…","Refreshing catalogue…")
                    else activityState.catalogueFeedback.ifEmpty { tr("Автоматически каждые 6 часов","Automatically every 6 hours") }
                row(tr("Обновить каталог каналов","Refresh channel catalogue"),info,"catalogue") {
                    if (!activityState.catalogueBusy) open(Option.CATALOG)
                }
                refreshGuideRow()
                group(tr("Об Эфирно","About Efirno"))
                row(tr("Все версии на GitHub","All releases on GitHub")) { open(Option.RELEASES) }
                row("GitHub","wendercurent/Efirno") { open(Option.GITHUB) }
                row(tr("Сборка ","Build ") + BuildConfig.VERSION_CODE,BuildConfig.VERSION_NAME) {
                    if (++taps == 5) { dismiss(); open(Option.VERSION) }
                }
            }
        }
        if (focused) { focusTag = selected; focusBody() }
        // An expanded progress row can extend below the phone screen. Keep it
        // visible if the user was on it, without scrolling away from other rows.
        val current = section
        val expandedId = when (current) {
            SettingsPage.SPEECH -> speech.busy?.id ?: speech.failed?.id
            SettingsPage.SUBTITLES,SettingsPage.GUIDE -> languages.busy.ifEmpty { languages.failedCode }.takeIf { it.isNotBlank() }
            SettingsPage.UPDATES -> when {
                activityState.preparingApk -> "install"
                activityState.guideTransfer != null && selected == "refresh-guide" -> "refresh-guide"
                else -> null
            }
            else -> null
        }
        viewport.post {
            if (section != current) return@post
            val tile = expandedId?.let { body.findViewWithTag<View>(it) }
            val bottom = before + viewport.height
            val scroll = if (tile != null && tile.top in before until bottom && tile.bottom > bottom)
                minOf(tile.top,tile.bottom - viewport.height) else before
            viewport.scrollTo(0,scroll)
        }
    }

    private fun appearance() {
        val styles = listOf(tr("Эфирно","Efirno"),tr("Кино · цвета обложки","Cinema · poster colours"),"OLED")
        val keys = listOf("standard","cinema","oled")
        val current = keys.indexOf(Performance.style).coerceAtLeast(0)
        val backgroundTitle = tr("Фон приложения","App background")
        row(backgroundTitle,styles[current]) {
            choose(backgroundTitle,styles,current) {
                prefs.edit().putString("style",keys[it]).apply()
                Performance.configure(a)
                open(Option.APPEARANCE)
            }
        }
        group(tr("Цвет интерфейса","Accent colour"))
        for (choice in Accent.entries) {
            val chosen = choice == Appearance.selected
            val id = "accent." + choice.key
            val tile = a.line().apply {
                tag = id
                isFocusable = true
                isSelected = chosen
                minimumHeight = a.dp(if (compactTv) 42 else 48)
                padding(14,7)
                background = a.states(if (chosen) deep else 0xff182635.toInt(),14)
                contentDescription = choice.title + if (chosen) tr(" · Выбрано"," · Selected") else ""
                place(ImageView(a).apply {
                    background = a.shape(a.getColor(choice.swatch),16)
                    if (chosen) {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(ink)
                        padding(4)
                    }
                },a.dp(26),a.dp(26),right=13)
                place(label(choice.title,if (wide) 16 else 15,if (chosen) mint else bright,true),0,WRAP,1f)
                if (chosen) place(label(tr("Выбрано","Selected"),13,mint),left=8)
                setOnFocusChangeListener { _,focused -> if (focused) focusTag = id }
                setOnClickListener {
                    if (choice == Appearance.selected) return@setOnClickListener
                    prefs.edit().putString(Accent.KEY,choice.key).apply()
                    Appearance.applyTo(a)
                    open(Option.APPEARANCE)
                    frame.background = SettingsGlow()
                    back.background = a.states(panel,24)
                    buildNavigation()
                    styleNavigation()
                    focusTag = id
                    populate()
                }
            }
            body.place(tile,MATCH,top=if (compactTv) 3 else 5)
        }
    }

    private fun updates() {
        val test = BuildConfig.APPLICATION_ID.endsWith(".debug")
        val last = prefs.getLong("lastCheck",0L)
        val checked = if (last == 0L) tr("Версия установлена на устройстве","Installed on this device") else
            tr("Последняя проверка · ","Last checked · ") +
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,Lang.locale)
                    .format(java.util.Date(last))
        val state = activityState
        val app = if (test) tr("Эфирно Тест","Efirno Test") else tr("Эфирно","Efirno")
        banner(app + "  " + BuildConfig.VERSION_NAME,checked)
        val status = state.feedback.ifEmpty {
            if (state.update != null) "" else state.release?.let {
                tr("Доступна версия ","Update available · ") + it.tag
            }.orEmpty()
        }
        row(tr("Проверить обновления","Check for updates"),status,"check-version",
            progress=if (state.update == null || state.preparingApk) null else ({ state.update })) { open(Option.UPDATES) }
        state.release?.let { release ->
            val action = if (test) tr("Открыть выпуск ","View release ") else tr("Скачать APK ","Download APK ")
            val help = if (state.preparingApk) "" else tr("С GitHub после подтверждения. Установка вручную.",
                "Download from GitHub after confirmation. Installation is manual.")
            row(action + release.tag,if (test) tr("Основная версия устанавливается отдельно.","The main app installs separately.") else help,
                "install",progress=if (state.preparingApk) ({ state.update }) else null) {
                open(Option.DOWNLOAD)
            }
        }
        if (!test) toggle("checkUpdates",tr("Проверять в фоне раз в сутки","Check daily in the background"),true)
    }

    private fun refreshGuideRow() {
        row(tr("Обновить телепрограмму","Refresh TV guide"),activityState.guideFeedback.ifEmpty { Labels.country(country) },
            "refresh-guide",progress=if (activityState.guideTransfer == null) null else ({ activityState.guideTransfer })) {
            if (activityState.guideTransfer == null) open(Option.GUIDE)
        }
    }

    private fun installDialog(m: SpeechModel) {
        val sources = m.mirrors().joinToString(" · ") { it.label }
        val text = tr("Загрузка ","Download ") + m.mb + tr(" МБ · нужно "," MB · requires ") + m.space +
            tr(" МБ свободного места. После установки выберите модель для эфира.",
                " MB free space. Select the model after installation.") + "\n" + sources + "\n\n" +
            tr("Уже скачали? Выберите исходный ZIP без распаковки.","Already downloaded? Select the original ZIP without extracting it.") +
            "\n" + m.id + ".zip"
        android.app.AlertDialog.Builder(a).setTitle(m.label).setMessage(text)
            .setNeutralButton(tr("Из ZIP","From ZIP")) { _,_ -> pickZip(m) }
            .setNegativeButton(tr("Отмена","Cancel"),null)
            .setPositiveButton(tr("Скачать","Download")) { _,_ -> speech.install(m) }.show()
    }

    private fun subtitles() {
        val from = cc.source
        val to = cc.target
        val voice = cc.listening
        val source = from.takeIf { it.isNotBlank() }?.let(::languageName) ?: tr("Язык не указан","Language unknown")
        val missing = listOf(from,to).filter { it in Languages.codes && it !in languages.installed }.distinct()
        val title = if (to.isBlank()) tr("Субтитры без перевода","Original subtitles")
            else "$source → " + languageName(to)
        val help = when {
            !cc.isEnabled && to.isNotBlank() -> tr("Субтитры выключены. Включите их, чтобы увидеть перевод.",
                "Captions are off. Turn them on to see the translation.")
            cc.listeningFailed -> tr("Распознавание не запустилось. Проверьте модель или выберите дорожку.",
                "Speech recognition failed. Check the model or use a channel track.")
            cc.needsText && to.isNotBlank() -> tr("Канал передаёт картинки. Для перевода выберите распознавание речи.",
                "Picture subtitles cannot be translated. Choose speech recognition.")
            to.isBlank() -> tr("Выберите язык перевода. Если канал не передаёт текст, в разделе «Источник и распознавание» скачайте и выберите модель языка речи.",
                "Choose a translation language. If there is no text track, download and select a model for the spoken language under Source and speech recognition.")
            !voice && player.channel != null && !cc.hasSignal -> tr("Ждём текст канала. Если его нет, выберите распознавание речи и модель языка эфира.",
                "Waiting for channel text. If none appears, select a speech model for the spoken language.")
            from.isEmpty() -> tr("Если канал не указал язык, задайте его в строке «Язык оригинала». Без текста понадобится распознавание речи.",
                "If the track has no language tag, set Original language. For streams without text, use speech recognition.")
            from == to -> tr("Языки совпадают. Видна только исходная строка. Выберите другой язык перевода.",
                "The languages match. Only the original is shown. Choose a different target language.")
            missing.isNotEmpty() -> tr("Для перевода на устройстве скачайте пакеты ниже. Английский встроен. Пока виден оригинал.",
                "Download the packs below for on-device translation. English is included. For now you see the original.")
            cc.problem.isNotBlank() -> cc.problem
            from !in Languages.codes -> tr("Для этого языка нужен системный переводчик Android. Можно выбрать другую дорожку.",
                "This language needs an Android system translator. You can choose a different track.")
            voice -> tr("Речь из плеера → текст Vosk → перевод на устройстве. Строки уточняются по мере распознавания.",
                "Player audio → Vosk text → on-device translation. Lines update as speech is recognised.")
            else -> tr("Перевод появится вместе с текстом канала. Если дорожка молчит, выберите распознавание речи.",
                "Translation starts when the channel sends text. If no text appears, choose speech recognition.")
        }
        banner(title,help)
        row(tr("Показывать субтитры","Show captions"),if (cc.isEnabled) on else off) { cc.select(!cc.isEnabled); populate() }
        val mode = when(cc.mode) {
            1 -> tr("Авто","Auto")
            2 -> tr("Всегда речь","Always speech")
            else -> tr("Только дорожка","Track only")
        }
        row(tr("Источник и распознавание","Source and speech recognition"),
            if (voice) "$mode · Vosk · $source" else mode + tr(" · выбрать модель речи"," · choose a speech model"),
            id=SettingsPage.SPEECH.name) { openPage(SettingsPage.SPEECH) }
        if (!voice) {
            val label = tr("Язык оригинала","Original language")
            val auto = tr("По метке дорожки","Use track language")
            row(label,if (cc.from.isNotBlank()) source else "$auto · $source") {
                val codes = listOf("") + Languages.codes
                choose(label,listOf(auto) + Languages.codes.map(::languageName),codes.indexOf(cc.from)) { cc.translateFrom(codes[it]) }
            }
        }
        val target = tr("Переводить на","Translate to")
        fun chooseLanguage(dual: Boolean) {
            val choices = Languages.codes
            val labels = choices.map { languageName(it) + if (it in languages.installed) "  ✓" else tr(" · скачать пакет"," · pack needed") }
            choose(target,labels,choices.indexOf(to)) {
                prefs.edit().putBoolean("cc.dual",dual).apply()
                cc.translateTo(choices[it])
            }
        }
        val views = listOf(tr("Только оригинал","Original only"),tr("Только перевод","Translation only"),
            tr("Оригинал и перевод","Original and translation"))
        val index = if (to.isEmpty()) 0 else if (cc.dual) 2 else 1
        val display = tr("Что показывать","Display")
        row(display,views[index]) {
            choose(display,views,index) {
                when {
                    it == 0 -> { cc.translateTo(""); if (!cc.isEnabled) cc.select(true) }
                    to.isEmpty() -> chooseLanguage(it == 2)
                    else -> {
                        prefs.edit().putBoolean("cc.dual",it == 2).apply()
                        cc.select(true)
                    }
                }
            }
        }
        row(target,if (to.isEmpty()) off else languageName(to)) { chooseLanguage(cc.dual) }
        if (to.isNotEmpty() && from != to) {
            for (code in missing) pack(code)
            if (languages.failedCode.isBlank()) note(languages.error,true)
            note(tr("Google Translate работает на устройстве. Перевод может запаздывать и содержать ошибки. Звук остаётся исходным.",
                "Google Translate runs on this device. Translation can lag or contain errors. The audio stays unchanged."))
        }
        translationTest(from,to)
        if (cc.log.available) row(tr("История субтитров","Caption history"),tr("До 60 реплик этого эфира","Up to 60 lines from this channel")) { open(Option.HISTORY) }
        row(tr("Дорожки канала","Channel tracks"),cc.preferred.takeIf { it.isNotEmpty() }?.let(::languageName)
            ?: tr("Автовыбор","Auto")) { open(Option.CAPTIONS) }
        row(tr("Оформление","Appearance"),tr("Цвет, размер, шрифт и фон","Colour, size, type and background")) { open(Option.LOOK) }
        val delay = tr("Задержка дорожки","Track delay")
        val times = listOf(0,250,500,1000,1500,2000,3000,5000)
        val labels = times.map { "$it " + tr("мс","ms") }
        val ix = times.indexOf(prefs.getInt("cc.delay",0)).coerceAtLeast(0)
        row(delay,labels[ix]) { choose(delay,labels,ix) { prefs.edit().putInt("cc.delay",times[it]).apply() } }
        row(tr("Все пакеты перевода","All translation packs"),tr("Скачать или удалить","Download or delete")) { allPacks = true; openPage(SettingsPage.GUIDE) }
    }

    private fun recognition() {
        val active = cc.selectedModel
        val available = speech.memory().availMem / 1000000
        banner(tr("Субтитры из речи","Captions from speech"),
            tr("Выберите язык, на котором говорят в эфире, и скачайте модель. Нажмите на неё ещё раз для выбора режима. Звук обрабатывается на устройстве без микрофона. Перевод включается в «Субтитрах».",
               "Download a model for the spoken language. Select it again to choose a mode. Vosk uses player audio locally without a microphone. Choose the translation language under Subtitles."))
        val modes = listOf(tr("Только дорожка канала","Channel track only"),
            tr("Авто · когда канал не передаёт текст","Auto · when the channel has no captions"),
            tr("Всегда распознавать речь","Always use speech recognition"))
        val toggle = tr("Источник субтитров","Caption source")
        row(toggle,modes[cc.mode.coerceIn(0,2)]) {
            choose(toggle,modes,cc.mode) {
                if (it > 0 && active == null) toast(tr("Сначала скачайте и выберите модель","Download and select a model first"))
                else cc.setMode(it)
            }
        }
        toggle("speech.detect",tr("Определять язык речи · эксперимент","Detect spoken language · experimental"),false,cc::refreshVoice)
        if (prefs.getBoolean("speech.detect",false)) {
            note(tr("Сначала читаем язык аудиодорожки. Без метки сравниваем 6 секунд звука по установленным лёгким моделям. Нужны хотя бы две. Если результат неясен, используем выбранную модель.",
                "First check the audio tag. Without a tag, compare six seconds of sound using at least two installed light models. Keep the chosen model if unsure."))
            note(cc.detection)
        }
        row(tr("Перейти к субтитрам","Go to subtitles"),tr("Язык перевода и показ двух строк","Translation language and bilingual display")) { openPage(SettingsPage.SUBTITLES) }
        note(speech.ram.toString()+" MB RAM  ·  "+speech.cores+" CPU  ·  " +
            tr("свободно $available МБ ОЗУ и ","$available MB available RAM and ")+speech.free+tr(" МБ на диске"," MB free storage") +
            "\n" + tr("Оценка примерная. После 10 секунд звука появится замер скорости.",
                "Estimates only. A speed measurement appears after 10 seconds of audio."))
        for (m in speech.list) {
            val installed = speech.installed(m)
            val chosen = active == m
            val speed = prefs.getInt("speed."+m.id,-1)
            val measure = if (speed < 0) "" else "\n" + tr("На 10 с звука — ","10 s audio took ") + (speed/10.0) + tr(" с"," s") +
                if (speed >= 100) tr(" · отстаёт"," · slow") else tr(" · успевает"," · real time")
            val state = when {
                speech.busy == m -> tr("Нажмите для отмены","Tap to cancel")
                chosen -> tr("✓ Выбрана","✓ Selected")
                installed -> tr("Установлена · нажмите для выбора","Installed · select to activate")
                else -> tr("Скачать","Download")
            }
            val space = (if (installed) (m.expanded+999999)/1000000 else m.mb).toString() + tr(" МБ"," MB")
            row(m.label, "$state  ·  $space\n" + m.advice(speech.ram,speech.cores,speech.low) + measure,m.id,
                progress=if (speech.busy == m) ({ speech.progress }) else null,
                warning=if (speech.failed == m) speech.error else "") {
                when {
                    speech.busy == m -> speech.cancel()
                    speech.busy != null -> toast(tr("Дождитесь окончания загрузки","Wait for the current download"))
                    !installed -> installDialog(m)
                    else -> choose(m.label,listOf(modes[1],modes[2],tr("Удалить модель","Delete model")),
                        if (chosen) cc.mode-1 else -1) { choice ->
                        if (choice < 2) cc.useModel(m,choice+1)
                        else confirm(m.label,tr("Удалить файлы модели с устройства?","Delete these files from this device?"),tr("Удалить","Delete")) {
                            if (!speech.delete(m)) toast(tr("Остановите эфир перед удалением","Stop playback before deleting"))
                            else {
                                val edit = prefs.edit().remove("speed."+m.id)
                                prefs.all.filter { (k,v) -> k.startsWith("speech.model") && v == m.id }.keys.forEach { edit.remove(it) }
                                edit.apply()
                                if (chosen) cc.setMode(0)
                            }
                        }
                    }
                }
            }
            if (chosen) body.getChildAt(body.childCount-1).background = a.states(deep)
        }
    }

    private fun toast(value: String) = Toast.makeText(a,value,Toast.LENGTH_SHORT).show()

    private fun translation() {
        val from = guide.source(country)
        val to = guide.target
        val data = report()
        val name = Labels.country(country)
        val active = data.current
        val total = data.total
        val details = data.descriptions
        val today = data.available
        val area = if (Guide.sources(country).isEmpty()) tr("Для этой страны пока нет источника расписания.",
            "No guide provider for this country yet.")
        else if (active == 0 && activityState.guideTransfer != null) tr("Ищем расписание…","Checking listings…")
        else tr("Сейчас в программе $active из $total каналов. С описанием — $details. За ближайшие сутки — $today.",
            "Now showing on $active of $total channels. $details have descriptions. $today have listings in the next 24 hours.")
        banner(name + tr("  ·  Телегид","  ·  TV guide"),area + "\n" + tr(
            "Расписание приходит из интернета. Читать его можно без пакетов. В разделе «Программа» выберите время и канал.",
            "Listings come from the internet. No packs needed to read them. In Guide, choose a time and channel."))
        refreshGuideRow()
        val auto = prefs.getString("guide.from.$country","").isNullOrEmpty()
        row(tr("Перевод названий и описаний","Translate titles and descriptions"),
            if (to.isBlank()) tr("Выключен · показываем оригинал","Off · showing originals")
            else (if (auto) tr("Авто","Auto") else languageName(from)) + " → " + languageName(to)) { open(Option.GUIDE_TO) }
        val missing = data.missing
        val forGuide = when {
            to.isEmpty() -> tr("Выберите язык перевода, если хотите читать иностранные передачи на своём языке.",
                "Choose a target language to read foreign listings in your language.")
            active == 0 -> tr("Переводчик не создаёт расписание. Когда появятся передачи, здесь подскажем нужные языки.",
                "Translation cannot create missing listings. Suggested languages will appear when listings arrive.")
            missing.isNotEmpty() -> tr("Пока виден оригинал. Для перевода иностранных записей скачайте только указанные ниже языки.",
                "Originals stay visible. Download just the languages below to translate foreign listings.")
            data.foreign > 0 -> tr("Языки для текущих передач установлены. Переводим на устройстве. Возможны ошибки.",
                "Languages for current listings are ready. Translation runs on this device and may contain errors.")
            else -> tr("Для текущих передач скачивать ничего не нужно.","No downloads needed for current listings.")
        }
        note(forGuide)
        if (data.unsupported > 0) note(tr("Для части записей язык не поддерживается. Оставляем оригинал.",
            "Some listings use unsupported languages. Their originals stay visible."))
        lastIssue = guide.issue
        note(lastIssue,true)
        for (code in missing) pack(code)
        if (languages.failedCode.isBlank()) note(languages.error,true)
        translationTest(from,to)
        row(tr("Как работает перевод","How translation works"),tr("Для чего нужны пакеты и как перевести эфир","Language packs and live translation")) {
            android.app.AlertDialog.Builder(a).setTitle(tr("Что переводится","What gets translated")).setMessage(tr(
                "Телегид показывает названия и описания, которые присылают источники. Если есть русский текст, используем его сразу. Перевод не добавит отсутствующее описание.\n\nПакет — это модель Google Translate для одного языка. Английский встроен. Для перевода с английского на русский нужен русский пакет, с корейского на русский — корейский и русский. Каждый занимает около 30 МБ. Пакеты можно удалить.\n\nЗвук остаётся исходным. Для перевода речи откройте «Субтитры и речь». Когда канал не передаёт текст, в разделе «Источник и распознавание» выберите модель языка речи.",
                "Guide shows titles and descriptions from providers. Existing text in your chosen language is preferred. Translation cannot fill in missing descriptions.\n\nEach Google Translate pack covers one language. English is included. English to Russian needs Russian. Korean to Russian needs Korean and Russian. Each pack takes about 30 MB and can be removed.\n\nAudio stays unchanged. For live translation, open Captions and speech. If a channel has no text track, select a spoken language model under Source and speech recognition."))
                .setPositiveButton("OK",null).show()
        }
        row(tr("Язык оригинала","Source language"),
            if (auto) tr("Авто · по данным передачи. Измените, если язык указан неверно.","Auto · from listings. Change if the language is wrong.")
            else name + " · " + languageName(from)) { open(Option.GUIDE_FROM) }
        val managed = (languages.installed + languages.busy + languages.failedCode).filter { it in Languages.codes && it != "en" && it !in missing }
        note(tr("Пакеты Google Translate подходят и для субтитров. Английский встроен. Звук канала не меняется.",
            "Google Translate packs also work for subtitles. English is included. Audio stays unchanged."))
        for (code in managed) pack(code)
        row(if (allPacks) tr("Свернуть список","Collapse list") else tr("Другие языки","More languages"),
            tr("Скачивайте только нужные языки по Wi-Fi","Use Wi-Fi to download only what you need"),id="allPacks") {
            allPacks = !allPacks
            populate()
        }
        if (allPacks) for (code in (listOf(from,to,cc.source,cc.target) + Languages.codes).distinct())
            if (code in Languages.codes && code != "en" && code !in missing && code !in managed) pack(code)
    }

    private fun translationTest(from: String, to: String) {
        val target = to.ifEmpty { Lang.locale.language }
        val origin = from.takeIf { it.isNotBlank() && it != target && it in Languages.codes }
            ?: if (target == "en") "ru" else "en"
        row(tr("Проверить перевод","Test translation"),languageName(origin) + " → " + languageName(target) +
            tr(" · пример текста"," · sample text")) {
            TranslationCheck.show(a,origin,target)
        }
    }

    private fun pack(code: String) {
        val installed = code in languages.installed
        val action = if (installed) tr("Удалить","Delete") else tr("Скачать","Download")
        row(tr("Перевод · ","Translation · ") + languageName(code),when {
            languages.busy == code -> "Google Translate"
            installed -> tr("✓ Установлен · удалить","✓ Installed · delete")
            else -> "$action · ≈30 MB"
        },id=code,progress=if (languages.busy == code) ({ languages.progress }) else null,
            warning=if (languages.failedCode == code) languages.error else "") {
            if (languages.busy.isNotBlank()) toast(tr("Дождитесь завершения","Wait for completion"))
            else confirm(languageName(code),if (installed) tr("Удалить пакет перевода?","Delete translation pack?")
                else tr("Скачать языковой пакет Google Translate для перевода телегида и субтитров на устройстве? Около 30 МБ.","Download a Google Translate pack, about 30 MB?"),action) {
                languages.manage(a.applicationContext,code,installed)
            }
        }
    }

    private fun journey() {
        val visited = trip.countries
        val stars = trip.favorites
        banner(tr("Стран · ","Countries · ") + visited.size + tr("     Каналов · ","     Channels · ") + trip.count,
            tr("Засчитываем минуту непрерывного просмотра в режиме «Вокруг света». Геолокация не нужна.",
                "A minute of continuous World tour viewing counts as a visit. No location access needed."))
        val map = TravelMap(a,visited,stars)
        val expand = tr("Развернуть карту","Open full map")
        map.contentDescription = expand
        map.setOnClickListener { map.fullScreen(a,visited,stars) }
        val widthDp = a.resources.configuration.screenWidthDp
        body.place(map,MATCH,a.dp(((widthDp - if (wide) 275 else 32) * .41f).toInt().coerceIn(136,520)),top=10)
        row(expand,tr("Масштаб до 8× · OK или касание","Zoom up to 8× · OK or tap")) { map.performClick() }
        note(tr("Бирюзовый · посещено     Золотой · избранное","Teal · visited     Gold · favourite"))
        row(tr("Только новые страны","Unvisited countries only"),if (trip.unseen) on else off) { trip.unseen = !trip.unseen; populate() }
        if (visited.isNotEmpty()) {
            note(tr("Недавние страны · нажмите, чтобы отметить любимые","Recent countries · select to favourite"))
            val recent = trip.history
            for (code in (recent + visited.sorted()).distinct().sortedBy { it !in stars }) {
                row((if (code in stars) "★   " else "") + Labels.country(code),id=code) { trip.toggle(code); populate() }
            }
            row(tr("Очистить карту и историю","Clear map and history")) {
                confirm(tr("Сбросить путешествия?","Reset World tour?"),tr("Удалятся отметки, страны и статистика.","Visits, favourites and stats will be deleted."),tr("Очистить","Clear")) { trip.clear() }
            }
        }
    }
}

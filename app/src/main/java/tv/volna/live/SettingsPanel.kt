package tv.volna.live

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.content.res.ColorStateList
import android.os.Build
import android.view.*
import android.widget.*
import androidx.media3.common.util.UnstableApi

/** A local, equirectangular map. The list underneath also covers small island states. */
private class TravelMap(activity: Activity, visited: Set<String>, stars: Set<String>) : View(activity) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paths = listOf(Path(),Path(),Path())
    init {
        context.assets.open("world.tsv").bufferedReader().useLines { rows ->
            rows.forEach { row ->
                val code = row.substringBefore('\t')
                val path = paths[when(code) { in stars -> 2; in visited -> 1; else -> 0 }]
                val points = row.substringAfter('\t').split(' ')
                path.moveTo(points[0].toFloat(),points[1].toFloat())
                for (i in 2 until points.size step 2) path.lineTo(points[i].toFloat(),points[i+1].toFloat())
                path.close()
            }
        }
        background = context.shape(0xff102334.toInt(),16)
    }
    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width/1840f,height/760f)
        canvas.translate((width-1800*scale)/2,(height-700*scale)/2)
        canvas.scale(scale,scale)
        paint.color = 0xff1a3549.toInt()
        for (x in 0..1800 step 150) canvas.drawLine(x.toFloat(),0f,x.toFloat(),700f,paint)
        for (y in 0..700 step 150) canvas.drawLine(0f,y.toFloat(),1800f,y.toFloat(),paint)
        paths.forEachIndexed { index,path ->
            paint.color = intArrayOf(0xff3d566d.toInt(),mint,0xffffbf70.toInt())[index]
            paint.style = Paint.Style.FILL
            canvas.drawPath(path,paint)
            paint.color = 0xff122b3b.toInt()
            paint.strokeWidth = 2f
            paint.style = Paint.Style.STROKE
            canvas.drawPath(path,paint)
        }
    }
}

internal enum class Option {
    QUALITY, CATALOG, SIGNAL, GUIDE, HELP, REMOTE, CAPTIONS, LANGUAGE, UPDATES, DOWNLOAD, RELEASES, GITHUB, VERSION,
    LOOK, GUIDE_FROM, GUIDE_TO, DIAGNOSE, CC_TO
}

internal class SettingsActivityState {
    var update: TransferStatus? = null
    var preparingApk = false
    var release: Release? = null
    var feedback = ""
    var guideTransfer: TransferStatus? = null
    var guideFeedback = ""
}

@UnstableApi
internal class SettingsPanel(private val a: Activity, tv: Boolean, private val player: Playback,
    private val guide: GuideTranslation, private val country: String, private val open: (Option) -> Unit,
    private val activityState: SettingsActivityState, private val pickZip: (SpeechModel) -> Unit,
    private val refreshTranslation: () -> Unit) : Dialog(a, android.R.style.Theme_Material_NoActionBar) {
    private val prefs = a.getSharedPreferences("volna",0)
    private val cc = player.captions
    private val speech = SpeechModels.get(a)
    private val languages = Languages.shared
    private val trip = player.journey
    val wide = tv || a.resources.configuration.screenWidthDp >= 670
    private val nav = a.line(true)
    private val body = a.line(true)
    private val viewport = ScrollView(a).apply { addView(body); isFocusable = false }
    private val rail = ScrollView(a).apply { addView(nav); isFocusable = false }
    private val heading = a.text("",if (wide) 24 else 22,bright,true)
    private val back = a.icon(R.drawable.ic_back,tr("Назад","Back"),panel) { goBack() }
    var section = if (wide) 0 else -1
        private set
    private var taps = 0
    private val tabs = listOf(
        Triple(R.drawable.ic_play,tr("Эфир","Playback"),tr("Качество, соединение","Quality, connection")),
        Triple(R.drawable.ic_cc,tr("Субтитры","Subtitles"),tr("Оформление и перевод","Appearance and translation")),
        Triple(R.drawable.ic_mic,tr("Распознавание","Speech recognition"),tr("Голосовые субтитры и модели","Voice captions and models")),
        Triple(R.drawable.ic_guide,tr("Телепрограмма","TV guide"),tr("Языки, перевод и пакеты","Languages and translation")),
        Triple(R.drawable.ic_shuffle,tr("Вокруг света","World tour"),tr("Карта и история","Map and history")),
        Triple(R.drawable.ic_remote,tr("Приложение","App"),tr("Язык, пульт и каталог","Language, remote, catalogue")),
        Triple(R.drawable.ic_owl,tr("Об Эфирно","About Efirno"),tr("Версия и обновления","Version and updates"))
    )
    private val off get() = tr("Выкл","Off")
    private val on get() = tr("Вкл","On")
    private val meters = mutableListOf<() -> Unit>()
    fun redrawProgress() { meters.forEach { it() } }
    val showingUpdates get() = isShowing && section == 6
    fun refreshUpdates() { if (showingUpdates) populate() }
    fun refreshGuide() { if (isShowing && section == 3) populate() }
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

    init {
        drawBehindSystemBars()
        val layout = a.line(true).apply {
            gravity = Gravity.TOP
            val h = if (wide) 22 else 14
            padding(h,10)
            place(a.line().apply {
                place(back,a.dp(44),a.dp(44))
                place(heading,0,WRAP,1f,14)
                place(a.efirnoLogo(),a.dp(if (wide) 110 else 78),a.dp(34))
            },MATCH,top=4,bottom=12)
            place(a.line().apply {
                gravity = Gravity.TOP
                place(rail,if (wide) a.dp(225) else MATCH,MATCH)
                place(viewport,0,MATCH,1f,if(wide) 22 else 0)
            },MATCH,0,1f)
        }
        val frame = FrameLayout(a).apply {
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
        tabs.forEachIndexed { i,(icon,title,sub) ->
            val tile = button(title,if (wide) "" else sub,icon) {
                select(i)
                focusBody()
            }
            tile.setOnFocusChangeListener { _,focused -> if (wide && focused && section != i) select(i) }
            nav.place(tile,MATCH,top=4,bottom=3)
        }
        select(section)
        setOnShowListener {
            if (wide) nav.getChildAt(section).requestFocus()
            else nav.getChildAt(0).requestFocus()
            speech.changed = { if (section == 2) populate() }
            speech.progressChanged = ::redrawProgress
            languages.progressChanged = ::redrawProgress
            var previous = languages.installed
            languages.changed = {
                if (previous != languages.installed) refreshTranslation()
                previous = languages.installed
                if (section == 3 || section == 1) populate()
            }
            languages.refresh()
        }
        setOnDismissListener {
            speech.changed = null
            languages.changed = null
            speech.progressChanged = null
            languages.progressChanged = null
        }
    }

    fun revealModel(id: String) {
        if (section != 2) return
        val tile = body.findViewWithTag<View>(id) ?: return
        tile.requestFocus()
        viewport.post { if (section == 2) viewport.scrollTo(0,tile.top) }
    }

    fun openPage(index: Int) { select(index); focusBody() }
    private fun select(index: Int) {
        section = index
        focusTag = null
        heading.text = if (wide || section < 0) tr("Настройки","Settings") else tabs[index].second
        rail.visibility = if (wide || index < 0) View.VISIBLE else View.GONE
        viewport.visibility = if (index >= 0) View.VISIBLE else View.GONE
        if (wide) for (i in tabs.indices) nav.getChildAt(i).background = a.states(if (index==i) deep else 0,14)
        viewport.scrollTo(0,0)
        populate()
    }

    private fun focusBody() {
        (body.findViewWithTag<View>(focusTag) ?: (0 until body.childCount).map { body.getChildAt(it) }
            .firstOrNull { it.isFocusable })?.requestFocus()
    }

    private fun goBack() {
        val i = section
        if (wide && viewport.hasFocus()) nav.getChildAt(i).requestFocus()
        else if (!wide && i >= 0) { select(-1); nav.getChildAt(i).requestFocus() }
        else dismiss()
    }

    @Deprecated("Legacy Android TV navigation")
    override fun onBackPressed() = goBack()
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (wide && event.action == KeyEvent.ACTION_DOWN) {
            if (rail.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { focusBody(); return true }
            if (viewport.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                nav.getChildAt(section).requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isShowing && section >= 0) populate()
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
                       warning: String = "", click: () -> Unit) = a.line().apply {
        isFocusable = true
        minimumHeight = a.dp(50)
        padding(13,11)
        background = a.states(0xff182635.toInt(),14)
        if (icon != 0) place(ImageView(a).apply { setImageResource(icon); setColorFilter(mint) },a.dp(21),a.dp(21),right=12)
        place(a.line(true).apply {
            place(label(title,15,bright,true),MATCH)
            if (sub.isNotBlank()) place(label(sub,13,muted),MATCH,top=4)
            if (progress != null) meter(progress)
            if (warning.isNotEmpty()) place(label(warning,13,0xffffbc83.toInt()),MATCH,top=6)
        },0,WRAP,1f)
        if (!wide || icon == 0) place(a.text("›",22,mint),left=8)
        setOnClickListener { click() }
    }

    private fun row(title: String, value: String = "", id: String = title,
                    progress: (() -> TransferStatus?)? = null, warning: String = "", action: () -> Unit) {
        val tile = button(title,value,0,progress,warning,action)
        tile.tag = id
        tile.setOnFocusChangeListener { _,focused -> if (focused) focusTag = id }
        body.place(tile,MATCH,top=5)
    }

    private fun note(msg: String, warning: Boolean = false) {
        if (msg.isNotBlank()) body.place(label(msg,13,if (warning) 0xffffbc83.toInt() else muted),MATCH,left=4,top=10,bottom=5)
    }

    private fun banner(title: String, sub: String) {
        body.place(a.line(true).apply {
            padding(16,14)
            background = SettingsGlow(a.dp(18).toFloat())
            place(label(title,if (wide) 21 else 18,mint,true),MATCH)
            place(label(sub,13,bright),MATCH,top=6)
        },MATCH,bottom=4)
    }

    private fun toggle(key: String, title: String, default: Boolean, action: () -> Unit = {}) {
        val value = prefs.getBoolean(key,default)
        row(title,if (value) on else off) { prefs.edit().putBoolean(key,!value).apply(); action(); populate() }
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

    private fun populate() {
        if (section < 0) return
        val focused = body.hasFocus()
        val selected = focusTag
        val before = viewport.scrollY
        body.removeAllViews()
        meters.clear()
        val (_,title,sub) = tabs[section]
        when (section) {
            0 -> {
                banner(tr("Прямой эфир","Live TV"),tr("Плеер учитывает время запуска и сбои. Источник запоминается после 30 секунд непрерывного просмотра.",
                    "The player learns from startup time and stalls. A source is saved after 30 seconds of continuous playback."))
                row(tr("Качество видео","Video quality"),if (player.limit == 0) tr("Авто","Auto") else "${player.limit}p") { open(Option.QUALITY) }
                val mode = tr("Буферизация","Buffering")
                row(mode,player.bufferMode.label) {
                    choose(mode,listOf(tr("Быстрый · меньше ожидания","Fast · shorter wait"),
                        tr("Сбалансированный","Balanced"),tr("Стабильный · запас до 15 с от эфира","Stable · target 15 s behind live")),
                        player.bufferMode.ordinal) { prefs.edit().putInt("buffer",it).apply() }
                }
                toggle("remember",tr("Помнить качество и субтитры по каналам","Remember quality and subtitles per channel"),true) {
                    cc.forChannel(player.channel); cc.refreshVoice()
                }
                if (android.os.Build.VERSION.SDK_INT >= 34) toggle("http.modern",tr("HTTP/2 и HTTP/3 при поддержке","HTTP/2 and HTTP/3 when supported"),true)
                note(tr("Настройки сети действуют со следующего подключения. Запас зависит от вещателя.",
                    "Network settings apply on the next connection. The buffer depends on the broadcaster."))
                row(tr("Диагностика эфира","Stream diagnostics")) { open(Option.DIAGNOSE) }
                row(tr("Проверить сигнал","Check signal")) { dismiss(); open(Option.SIGNAL) }
            }
            1 -> {
                banner(title,tr("Для эфира без текста выберите модель в разделе «Распознавание».",
                    "For streams without text, choose a model under Speech recognition."))
                row(tr("Показывать субтитры","Show captions"),if (cc.isEnabled) on else off) { cc.select(!cc.isEnabled); populate() }
                row(tr("Оформление","Appearance"),tr("Цвет, размер, шрифт и фон","Colour, size, type and background")) { open(Option.LOOK) }
                row(tr("Дорожки и язык","Tracks and language"),cc.preferred.ifBlank { tr("Авто","Auto") }) { open(Option.CAPTIONS) }
                row(tr("Перевод субтитров","Caption translation"),cc.target.takeIf { it.isNotBlank() }?.let(::languageName) ?: off) { open(Option.CC_TO) }
                toggle("cc.dual",tr("Оригинал и перевод","Original and translation"),false,cc::refreshVoice)
                val delay = tr("Задержка дорожки","Track delay")
                val times = listOf(0,250,500,1000,1500,2000,3000,5000)
                val labels = times.map { "$it " + tr("мс","ms") }
                val index = times.indexOf(prefs.getInt("cc.delay",0)).coerceAtLeast(0)
                row(delay,labels[index]) { choose(delay,labels,index) { prefs.edit().putInt("cc.delay",times[it]).apply() } }
                row(tr("Языковые пакеты","Translation packs"),"Google Translate") { select(3); focusBody() }
            }
            2 -> recognition()
            3 -> translation()
            4 -> journey()
            5 -> {
                banner(title,sub)
                row("Язык · Language",languageName(Lang.locale.language)) { open(Option.LANGUAGE) }
                row(tr("Пульт","Remote control"),tr("Действия стрелок во время просмотра","Arrow keys during playback")) { open(Option.REMOTE) }
                row(tr("Обновить каталог","Refresh catalogue")) { open(Option.CATALOG) }
                row(tr("Управление и источники","Controls and sources")) { open(Option.HELP) }
            }
            6 -> {
                updates()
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
            2 -> speech.busy?.id ?: speech.failed?.id
            3 -> languages.busy.ifEmpty { languages.failedCode }.takeIf { it.isNotBlank() }
            6 -> if (activityState.preparingApk) "install" else null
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

    private fun updates() {
        val last = prefs.getLong("lastCheck",0L)
        val checked = if (last == 0L) tr("Проверить на GitHub","Check GitHub") else
            tr("Последняя проверка · ","Last checked · ") +
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,Lang.locale)
                    .format(java.util.Date(last))
        banner(tr("Эфирно","Efirno") + "  " + BuildConfig.VERSION_NAME,checked)
        val state = activityState
        row(tr("Проверить обновления","Check for updates"),state.feedback,
            progress=if (state.update == null || state.preparingApk) null else ({ state.update })) { open(Option.UPDATES) }
        state.release?.let { release ->
            val cached = Updates.apk(a,release).isFile
            val action = if (cached) tr("Установить ","Install ") else tr("Скачать и установить ","Download and install ")
            val help = if (state.preparingApk) "" else if (Updates.canInstall(a))
                tr("Подтвердите обновление в Android.","Confirm the update in Android.")
            else tr("Разрешите установку из Эфирно и вернитесь назад для подтверждения.",
                "Allow installs from Efirno and go back to confirm the update.")
            row(action + release.tag,help,"install",progress=if (state.preparingApk) ({ state.update }) else null) {
                open(Option.DOWNLOAD)
            }
        }
        toggle("checkUpdates",tr("Проверять раз в сутки","Check daily"),true)
        row(tr("Все версии на GitHub","All releases on GitHub")) { open(Option.RELEASES) }
        row("GitHub","wendercurent/Efirno") { open(Option.GITHUB) }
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

    private fun recognition() {
        val active = cc.selectedModel
        val available = speech.memory().availMem / 1000000
        banner(tr("Голосовые субтитры","Voice captions"),
            tr("Выберите язык речи в эфире. Vosk обрабатывает звук плеера на устройстве, без микрофона и отправки звука в сеть. Возможны ошибки и задержка.",
               "Choose the spoken language. Vosk processes player audio locally without a microphone or audio uploads. Expect errors and delay."))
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
                installed -> tr("Установлена","Installed")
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
        banner(tr("Телепрограмма","TV guide"),tr(
            "Перевод названий и описаний работает на устройстве. Ищите по оригиналу или переводу. Нужны оба языка, английский уже встроен.",
            "Titles and descriptions are translated locally. Search original or translated titles. Install both languages. English is included."))
        row(tr("Обновить программу","Refresh guide"),activityState.guideFeedback.ifEmpty { Labels.country(country) },
            progress=if (activityState.guideTransfer == null) null else ({ activityState.guideTransfer })) {
            if (activityState.guideTransfer == null) open(Option.GUIDE)
        }
        row(tr("Язык программы","Guide language"),languageName(from)) { open(Option.GUIDE_FROM) }
        row(tr("Переводить на","Translate to"),if (to.isBlank()) off else languageName(to)) { open(Option.GUIDE_TO) }
        note(guide.issue,true)
        note(tr("Пакеты Google Translate подходят и для субтитров. Возможны ошибки. Загружайте по Wi-Fi.",
            "Google Translate packs also work for captions. Translation may contain errors. Use Wi-Fi."))
        if (languages.failedCode.isBlank()) note(languages.error,true)
        val preferred = listOf(from,to,cc.selectedModel?.lang,cc.target)
        for (code in Languages.codes.filterNot { it == "en" }.sortedBy { it !in preferred }) {
            val installed = code in languages.installed
            val action = if (installed) tr("Удалить","Delete") else tr("Скачать","Download")
            row(languageName(code),when {
                languages.busy == code -> "Google Translate"
                installed -> tr("✓ Установлен · удалить","✓ Installed · delete")
                else -> "$action · ≈30 MB"
            },id=code,progress=if (languages.busy == code) ({ languages.progress }) else null,
                warning=if (languages.failedCode == code) languages.error else "") {
                if (languages.busy.isNotBlank()) toast(tr("Дождитесь завершения","Wait for completion"))
                else confirm(languageName(code),if (installed) tr("Удалить пакет перевода?","Delete translation pack?")
                    else tr("Загрузить пакет Google Translate, около 30 МБ?","Download a Google Translate pack, about 30 MB?"),action) {
                    languages.manage(a.applicationContext,code,installed)
                }
            }
        }
    }

    private fun journey() {
        val visited = trip.countries
        val stars = trip.favorites
        banner(tr("Стран · ","Countries · ") + visited.size + tr("     Каналов · ","     Channels · ") + trip.count,
            tr("Засчитываем минуту непрерывного просмотра в режиме «Вокруг света». Геолокация не нужна.",
                "A minute of continuous World tour viewing counts as a visit. No location access needed."))
        body.place(TravelMap(a,visited,stars),MATCH,a.dp(if (wide) 182 else 144),top=10)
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

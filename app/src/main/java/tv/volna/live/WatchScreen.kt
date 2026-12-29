package tv.volna.live

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
internal class WatchScreen(
    private val a: Activity,
    root: FrameLayout,
    logos: Logos,
    health: StreamHealth,
    back: () -> Unit,
    private val zap: (Int) -> Unit,
    favorite: (Channel) -> Unit,
    sources: () -> Unit,
    quality: () -> Unit,
    similar: () -> Unit,
    private val minimize: () -> Unit,
    private val viewed: (Channel) -> Unit,
    private val guide: (Channel) -> Unit,
    captions: () -> Unit,
    private val skipFailedTour: () -> Boolean,
    reception: Reception,
    private val tv: Boolean
) {
    private val frame = FrameLayout(a)
    private val video = PlayerView(a).apply { useController = false; isFocusable = false }
    private val overlay = FrameLayout(a)
    private val controlHint = a.text("",14,bright,true).apply {
        background = a.shape(0xf2101b28.toInt(),10)
        padding(12,6)
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val transportHint = a.text("",13,bright,true).apply {
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val channelHint = a.text("",16,bright,true).apply {
        background = a.shape(0xe5101b28.toInt(),14)
        padding(15,10)
        isSingleLine = false
        maxLines = 2
        visibility = View.GONE
    }
    private val fadeHint = Runnable { channelHint.appear(false) }
    private val identity = ChannelBadge(a, logos)
    private val live = a.text(tr("В ЭФИРЕ", "LIVE"), 11, Color.WHITE, true).apply {
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        padding(9, 5)
        background = a.shape(0xffda3552.toInt(), 7)
    }
    private val name = a.text("", 19, bright, true)
    private val info = a.text("", 13, muted)
    private val upcoming = a.text("",13,muted).apply { visibility = View.GONE }
    private val resolution = a.text("", 13, bold = true).apply { gravity = Gravity.CENTER }
    private val timeline = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressBackgroundTintList = ColorStateList.valueOf(0x55ffffff)
    }
    private val notice = a.text("", 15, bright).apply {
        isSingleLine = false
        gravity = Gravity.CENTER
        padding(18, 12)
        background = a.shape(0xdd111926.toInt())
    }
    private val cc = a.icon(R.drawable.ic_cc,tr("Субтитры","Subtitles"),click = ::toggleCaptions).apply {
        visibility = View.GONE
        setOnLongClickListener { captions(); true }
    }
    private val prefs = a.getSharedPreferences("volna",0)
    private var lastControl: View? = null
    private val consumed = mutableSetOf<Int>()
    private lateinit var topRow: LinearLayout
    var touring = false
    private val retry = a.action(tr("Повторить", "Retry")) { player.channel?.let { play(it, isLiked, player.manualIndex) } }
    private val alternatives = a.action(tr("Похожие", "Similar"), similar)
    private val miniButton = a.icon(R.drawable.ic_mini, tr("Мини-плеер", "Mini player"), click = minimize)
    private val programmes = a.icon(R.drawable.ic_guide, tr("Программа канала", "Channel guide")) {
        player.channel?.let(guide)
    }
    var miniGuide: () -> Unit = {}
    private val browseGuide = a.icon(R.drawable.ic_channels,tr("Программа всех каналов","All channel listings")) { miniGuide() }
    private val miniControls = a.line()
    private val miniPause = a.icon(R.drawable.ic_pause,tr("Пауза","Pause")) { pause() }
    private val miniPaused = a.text(tr("Пауза","Paused"),13,bright,true).apply {
        padding(10,5)
        background=a.shape(0xe50f1822.toInt(),10)
        visibility=View.GONE
    }
    private val miniLabel = a.text("",16,bright,true)
    private val miniInfo = a.text("",13,muted)
    private val miniDescription = a.line(true).apply {
        appear(false)
        place(miniLabel, MATCH)
        place(miniInfo, MATCH, top = 5)
    }
    private val clock = TextClock(a)
    private var recorded = false
    var mini = false
        private set
    val full get() = visible && !mini
    private val heart = a.icon(R.drawable.ic_heart, tr("Избранное", "Favourites")) { player.channel?.let(favorite) }
    private val pause = a.icon(R.drawable.ic_pause, tr("Пауза", "Pause")) { pause() }.apply { padding(14) }
    private val source = a.action(tr("Источник", "Source"), sources)
    private val qualityButton = a.action(tr("Авто", "Auto"), quality)
    private val transport = a.line()
    private val bottom = a.line(true)
    private val actions = a.line()
    private var isLiked = false
    private var paused = false
    private var actionWidth = 0
    private val hideControls = Runnable { hidePanel() }
    val visible get() = frame.visibility == View.VISIBLE
    val player: Playback = Playback(a, video, health, ::status, ::playing, reception)
    var schedule = Schedule()
        set(value) {
            field = value
            refreshInfo()
        }

    private fun updateCaptions() {
        val state = player.captions
        if (!state.hasSignal && cc.hasFocus()) {
            (if (programmes.isShown) programmes else heart).requestFocus()
        }
        cc.appear(state.hasSignal || state.log.available)
        cc.controlColor(if (state.isEnabled) mint else bright)
        cc.contentDescription = if (state.speaking) tr("Автосубтитры · выключить","Auto captions · turn off") else if (state.isEnabled) tr("Выключить субтитры","Turn off subtitles")
            else tr("Включить субтитры","Turn on subtitles")
        if (cc.hasFocus()) controlHint.text = cc.contentDescription
    }

    private fun ImageView.controlColor(normal: Int) {
        if (!tv) setColorFilter(normal) else {
            clearColorFilter()
            imageTintList = focusColors(normal)
        }
    }

    // Keep playback, focus, pause state and the controls timeout intact when changing colours.
    fun refreshAppearance() {
        val accent = ColorStateList.valueOf(mint)
        resolution.setTextColor(accent)
        timeline.progressTintList = accent
        if (paused) live.background = a.shape(panel, 7)
        retry.background = a.states()
        alternatives.background = a.states(deep)
        alternatives.setTextColor(accent)
        for (button in listOf(source, qualityButton)) {
            button.background = if (tv) a.focusBackground(0xc41a2330.toInt(),22) else a.states(0x25ffffff,22)
            if (tv) button.setTextColor(focusColors(bright))
            button.compoundDrawableTintList = if (tv) focusColors(mint) else accent
        }
        styleControls(topRow, 0x990f1927.toInt(), 0xbb0f1927.toInt())
        styleControls(transport, 0x33ffffff, 0xcc263345.toInt())
        styleControls(miniControls, 0xbb0f1822.toInt(), 0xcc0f1822.toInt())
    }

    private fun styleControls(row: LinearLayout, touchBase: Int, tvBase: Int) {
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as? ImageView ?: continue
            if (!button.isFocusable) continue
            button.background = when {
                tv -> a.focusBackground(tvBase,32)
                button == pause -> StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), a.shape(Color.WHITE,34,mint))
                    addState(intArrayOf(android.R.attr.state_pressed), a.shape(Color.WHITE,34))
                    addState(intArrayOf(), a.shape(mint,34))
                }
                else -> a.states(if (button == miniPause) tvBase else touchBase,24)
            }
            button.controlColor(when {
                button == heart && isLiked -> mint
                button == cc && player.captions.isEnabled -> mint
                button == pause && !tv -> ink
                else -> bright
            })
        }
    }

    private fun bindControlHints(row: LinearLayout) {
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as? ImageView ?: continue
            if (!button.isFocusable) continue
            button.setOnFocusChangeListener { v, focused ->
                val hint = if (row == topRow) controlHint else transportHint
                if (focused) {
                    hint.text = v.contentDescription
                    if (row == topRow) {
                        val align = if (i == 0) Gravity.START else Gravity.END
                        val params = hint.layoutParams as FrameLayout.LayoutParams
                        params.gravity = Gravity.TOP or align
                        hint.layoutParams = params
                    }
                }
                hint.appear(focused)
            }
        }
    }

    private fun toggleCaptions() {
        val state = player.captions
        val message = when {
            !state.hasSignal && state.log.available -> tr("Удерживайте CC для истории субтитров","Hold CC for caption history")
            !state.hasSignal -> if (state.available().isEmpty())
                tr("В этом эфире пока нет дорожки субтитров","No subtitle track in this stream yet")
            else tr("Дорожка есть, ждём первую реплику","Track found, waiting for the first caption")
            state.isEnabled -> {
                state.select(false)
                tr("Субтитры выключены","Subtitles off")
            }
            else -> {
                state.select(true)
                tr("Субтитры включены · Удерживайте CC для выбора языка",
                    "Subtitles on · Hold CC to choose a language")
            }
        }
        if (state.hasSignal && state.isEnabled && overlay.visibility == View.VISIBLE) hidePanel()
        topMessage(message)
    }

    private fun topMessage(message: String) {
        if (!full) return
        val params = channelHint.layoutParams as FrameLayout.LayoutParams
        params.topMargin = a.dp(if (overlay.visibility == View.VISIBLE) 70 else 22)
        channelHint.layoutParams = params
        channelHint.removeCallbacks(fadeHint)
        channelHint.text = message
        channelHint.appear(true)
        channelHint.postDelayed(fadeHint,2800)
    }

    private fun positionCaptions() {
        val subtitles = player.captions.overlay
        var inset = 0
        if (full && overlay.visibility == View.VISIBLE && subtitles.height > 0) {
            val videoPosition = IntArray(2)
            val barPosition = IntArray(2)
            subtitles.getLocationInWindow(videoPosition)
            bottom.getLocationInWindow(barPosition)
            val controls = barPosition[1] + bottom.paddingTop
            inset = (videoPosition[1] + subtitles.height - controls).coerceIn(0,subtitles.height / 2)
        }
        if (subtitles.paddingBottom != inset) subtitles.setPadding(0,0,0,inset)
    }

    fun refreshInfo() {
        val c = player.channel ?: return
        val now = System.currentTimeMillis()
        val show = schedule.current(c.id, now)
        val next = schedule.next(c.id, now)
        miniLabel.text = c.name
        miniInfo.text = show?.displayTitle ?: next?.let { tr("Далее   ","Next   ") + it.displayTitle }
            ?: Labels.category(c.genres.first())
        timeline.visibility = if (show == null) View.INVISIBLE else View.VISIBLE
        timeline.progress = if (show == null) 0 else ((now - show.start) * 100 / (show.end - show.start)).toInt()
        val compact = a.resources.configuration.screenWidthDp < 600
        info.isSingleLine = false
        info.maxLines = if (compact) 2 else 1
        info.ellipsize = android.text.TextUtils.TruncateAt.END
        val left = if (show == null) 0 else (show.end - now + 59999)/60000
        info.setTextColor(if (show == null) muted else bright)
        info.text = if (show == null) Labels.category(c.genres.first()) + "  ·  " +
            (c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country))
        else show.hours() + "   " + show.displayTitle
        upcoming.appear(show != null && (!compact || a.resources.configuration.screenHeightDp > 440))
        upcoming.isSingleLine = false
        upcoming.maxLines = if (compact) 3 else 1
        upcoming.ellipsize = android.text.TextUtils.TruncateAt.END
        val remaining = tr("Осталось $left мин","$left min left")
        upcoming.text = if (next == null || next.title == show?.title) remaining else {
            val separator = if (compact) "\n" else "   ·   "
            remaining + separator + tr("Далее  ","Next  ") + next.displayTitle
        }
    }

    init {
        player.captions.changed = ::updateCaptions
        player.captions.notifyUser = ::topMessage
        val reposition = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionCaptions() }
        player.captions.overlay.addOnLayoutChangeListener(reposition)
        bottom.addOnLayoutChangeListener(reposition)
        // Don't spend the controls timeout while the user is choosing a source or a quality limit.
        root.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (!focused) overlay.removeCallbacks(hideControls)
            else if (full && overlay.isShown) delayHide()
        }
        with(a) {
            frame.visibility = View.GONE
            frame.setBackgroundColor(Color.BLACK)
            root.addView(frame, MATCH, MATCH)
            root.addView(miniDescription, MATCH, WRAP)
            frame.addView(video, MATCH, MATCH)
            frame.addView(channelHint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply {
                setMargins(dp(22),dp(22),dp(22),0)
            })
            frame.addView(overlay, MATCH, MATCH)
            val top = line().apply {
                setPadding(dp(18), dp(14), dp(18), dp(28))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xf209101b.toInt(), 0x8709101b.toInt(), 0))
                place(icon(R.drawable.ic_back, tr("К каналам", "Back to channels"), click = back), dp(46), dp(46))
                place(efirnoLogo().apply { scaleType = ImageView.ScaleType.FIT_START },
                    0, dp(22), 1f, left = 14, right = 8)
                place(clock.apply {
                    textSize = 17f
                    format12Hour = "HH:mm"
                    format24Hour = "HH:mm"
                    setTextColor(bright)
                }, right = 14)
                place(cc, dp(46), dp(46), right = 6)
                place(browseGuide, dp(44), dp(44), right=4)
                place(programmes, dp(46), dp(46), right = 6)
                place(miniButton, dp(46), dp(46), right = 6)
                place(heart, dp(46), dp(46))
            }
            topRow = top
            overlay.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
            bottom.apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(0xfc080e19.toInt(), 0xec080e19.toInt(), 0xaa080e19.toInt(), 0))
                place(line().apply {
                    place(identity, dp(76), dp(50))
                    place(line(true).apply {
                        place(name, MATCH)
                        place(info, MATCH, top = 5)
                        place(upcoming, MATCH, top = 4)
                    }, 0, WRAP, 1f, 13, right = 8)
                    place(line(true).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        place(live)
                        place(resolution, top = 4)
                    })
                }, MATCH)
                place(timeline, MATCH, dp(4), top = 11, bottom = 10)
                transport.apply {
                    place(icon(R.drawable.ic_prev, tr("Предыдущий канал", "Previous channel")) { zap(-1) }, dp(46), dp(46))
                    place(pause, dp(56), dp(56), left = 18, right = 18)
                    place(icon(R.drawable.ic_next, tr("Следующий канал", "Next channel")) { zap(1) }, dp(46), dp(46))
                }
                listOf(source to R.drawable.ic_signal, qualityButton to R.drawable.ic_tune).forEach { (v, res) ->
                    val icon = getDrawable(res)!!.mutate()
                    icon.setBounds(0, 0, dp(20), dp(20))
                    v.setCompoundDrawables(icon, null, null, null)
                    v.compoundDrawablePadding = dp(8)
                    v.padding(12, 9)
                    v.textSize = 14f
                }
                place(actions, MATCH)
            }
            overlay.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            val center = line(true).apply {
                gravity = Gravity.CENTER
                place(notice)
                place(line().apply {
                    place(retry)
                    place(alternatives, left = 8)
                }, top = 8)
            }
            frame.addView(center, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER).apply {
                setMargins(dp(15), 0, dp(15), 0)
            })
            miniControls.apply {
                appear(false)
                place(icon(R.drawable.ic_fullscreen, tr("На весь экран", "Full screen"), click = minimize), dp(44), dp(44))
                place(miniPause,dp(44),dp(44),left=5)
                place(icon(R.drawable.ic_close, tr("Закрыть эфир", "Close stream"), click = back), dp(44), dp(44), left = 5)
            }
            frame.addView(miniControls, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
            frame.addView(miniPaused,FrameLayout.LayoutParams(WRAP,WRAP,Gravity.BOTTOM or Gravity.START).apply {
                leftMargin=dp(8)
                bottomMargin=dp(8)
            })
            if (tv) {
                overlay.addView(controlHint,FrameLayout.LayoutParams(WRAP,WRAP,Gravity.TOP or Gravity.END).apply {
                    setMargins(dp(18),dp(66),dp(18),0)
                })
                overlay.addView(transportHint,FrameLayout.LayoutParams(WRAP,WRAP,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin=dp(4)
                })
                bindControlHints(top)
                bindControlHints(transport)
            }
            refreshAppearance()
            frame.isFocusable = true
            val toggle = View.OnClickListener {
                if (mini) minimize()
                else if (overlay.visibility == View.VISIBLE) hidePanel() else show()
            }
            frame.setOnClickListener(toggle)
            video.setOnClickListener(toggle)
            resize()
        }
    }

    fun resize() {
        val width = a.resources.configuration.screenWidthDp
        val compact = width < 550
        clock.appear(width >= 460)
        name.textSize = if (compact) 18f else 23f
        name.typeface = android.graphics.Typeface.DEFAULT_BOLD
        info.textSize = if (compact) 12f else if (tv) 17f else 14f
        upcoming.textSize = if (tv) 15f else 13f
        if (tv) upcoming.setTextColor(0xffc4d2e2.toInt())
        notice.maxWidth = a.dp(if (compact) 300 else 440)
        val side = a.dp(if (compact) 16 else 32)
        bottom.setPadding(side, a.dp(if (compact) 32 else 65), side, a.dp(if (compact || tv) 26 else 18))
        actions.removeAllViews()
        if (transport.parent == bottom) bottom.removeView(transport)
        if (compact) {
            actionWidth = (a.dp(width-42))/2
            bottom.addView(transport, bottom.indexOfChild(actions),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = a.dp(14) })
            actions.place(source, 0, WRAP, 1f, right = 5)
            actions.place(qualityButton, 0, WRAP, 1f, left = 5)
        } else {
            actionWidth = a.dp(((width-64-184-24)/2).coerceAtMost(204))
            actions.place(source, actionWidth)
            actions.place(View(a), 0, 0, 1f)
            actions.place(transport)
            actions.place(View(a), 0, 0, 1f)
            actions.place(qualityButton, actionWidth)
        }
        if (full) {
            updateButtons()
            refreshInfo()
            if (retry.visibility == View.VISIBLE) retry.requestFocus() else restoreControl()
        }
    }

    fun preview(c:Channel) {
        if (c.restricted || Performance.light || (visible && !player.previewing)) return
        if (player.previewing && player.channel?.id==c.id) return
        frame.visibility=View.VISIBLE
        frame.keepScreenOn=false
        recorded=false
        touring=false
        paused=false
        player.touring=false
        compact(true)
        miniPause.appear(false)
        retry.appear(false)
        alternatives.appear(false)
        notice.appear(false)
        player.play(c,preview=true)
        refreshInfo()
    }

    fun play(c: Channel, liked: Boolean, start: Int? = null) {
        if (!visible) lastControl = null
        recorded = false
        miniButton.appear(!c.restricted && !touring)
        programmes.appear(!c.restricted)
        browseGuide.appear(!c.restricted && !touring)
        frame.visibility = View.VISIBLE
        frame.keepScreenOn = true
        immersive(true)
        identity.bind(c)
        name.text = if (touring) Labels.country(c.country) + "   ·   " + c.name else c.name
        live.visibility = View.INVISIBLE
        info.text = Labels.category(c.categories.first()) + "  ·  " +
            (c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country))
        resolution.text = ""
        liked(liked)
        paused = false
        updatePause()
        player.touring = touring
        if (start!=null || player.channel?.id!=c.id || !player.promote()) player.play(c,start)
        else { status("",false); if (player.receivedFrame) player.channel?.let { if (!recorded) viewed(it) } }
        updateButtons()
        refreshInfo()
        show()
    }

    fun liked(value: Boolean) {
        isLiked = value
        heart.setImageResource(if (value) R.drawable.ic_liked else R.drawable.ic_heart)
        heart.controlColor(if (value) mint else bright)
        heart.contentDescription = if (value) tr("Из избранного", "Remove from favourites") else tr("В избранное", "Add to favourites")
        if (heart.hasFocus()) controlHint.text = heart.contentDescription
        delayHide()
    }

    fun updateButtons() {
        val total = player.channel?.sources?.size ?: 0
        val index = player.index + 1
        val label = tr("Источник","Source")
        val numbered = if (total > 1) "$label $index/$total" else label
        val limit = if (player.limit == 0) tr("Авто", "Auto") else tr("до ", "up to ") + player.limit + "p"
        source.buttonLabel(numbered,label)
        qualityButton.buttonLabel(tr("Качество · ","Quality · ") + limit,limit)
        delayHide()
    }

    private fun TextView.buttonLabel(long: String, short: String) {
        val available = actionWidth - compoundPaddingLeft - compoundPaddingRight
        val value = if (paint.measureText(long) <= available) long else short
        if (text != value) text = value
        contentDescription = long
    }

    private fun updatePause() {
        val label = when {
            !paused -> tr("Пауза","Pause")
            player.resumesLive -> tr("Вернуться в прямой эфир","Return to live")
            else -> tr("Продолжить","Resume")
        }
        val icon = if (paused) R.drawable.ic_play else R.drawable.ic_pause
        pause.setImageResource(icon)
        miniPause.setImageResource(icon)
        pause.contentDescription = label
        miniPause.contentDescription = label
        if (pause.hasFocus()) transportHint.text=label
        miniPaused.appear(mini && paused)
    }

    private fun pause() {
        if (retry.visibility == View.VISIBLE) return
        paused = !player.pauseOrPlay()
        updatePause()
        live.text = if (paused) tr("ПАУЗА", "PAUSED") else tr("В ЭФИРЕ", "LIVE")
        live.background = a.shape(if (paused) panel else 0xffda3552.toInt(), 7)
        delayHide()
    }

    private fun status(message: String, failed: Boolean) {
        if (player.previewing) {
            notice.text=if(failed) tr("Предпросмотр недоступен","Preview unavailable") else message
            notice.appear(message.isNotEmpty())
            return
        }
        if (message.isNotBlank()) live.visibility = View.INVISIBLE
        if (failed && touring && skipFailedTour()) return
        miniButton.appear(!failed && !touring && player.channel?.restricted == false)
        notice.text = message
        notice.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        alternatives.visibility = if (failed && !touring && player.channel?.restricted == false) View.VISIBLE else View.GONE
        retry.visibility = if (failed) View.VISIBLE else View.GONE
        updateButtons()
        if (failed) {
            if (mini) minimize()
            show()
            retry.requestFocus()
        }
    }

    private fun playing(height: Int) {
        if (player.previewing) return
        if (!recorded && visible) {
            recorded = true
            player.channel?.let(viewed)
        }
        live.visibility = View.VISIBLE
        live.text = if (paused) tr("ПАУЗА", "PAUSED") else tr("В ЭФИРЕ", "LIVE")
        live.background = a.shape(if (paused) panel else 0xffda3552.toInt(), 7)
        resolution.text = if (height > 0) height.toString() + "p" else ""
    }

    private fun delayHide() {
        overlay.removeCallbacks(hideControls)
        if (full && overlay.isShown && overlay.hasWindowFocus() && !paused && retry.visibility != View.VISIBLE)
            overlay.postDelayed(hideControls, 4500)
    }

    private fun hidePanel() {
        if (retry.visibility == View.VISIBLE) return
        overlay.findFocus()?.let { lastControl = it }
        overlay.removeCallbacks(hideControls)
        overlay.visibility = View.GONE
        positionCaptions()
        frame.requestFocus()
    }

    private fun restoreControl() {
        if (overlay.hasFocus()) return
        (lastControl?.takeIf { it.isShown && it.isEnabled } ?: pause).requestFocus()
    }

    private fun show() {
        channelHint.removeCallbacks(fadeHint)
        channelHint.appear(false)
        refreshInfo()
        if (overlay.visibility != View.VISIBLE) {
            overlay.alpha = if (tv) 1f else 0f
            overlay.visibility = View.VISIBLE
            if (!tv) overlay.animate().alpha(1f).setDuration(150).start()
        }
        restoreControl()
        overlay.post { positionCaptions() }
        delayHide()
    }

    // A channel key should still change channels on the very next press.
    private fun remoteZap(direction: Int, hidden: Boolean) {
        val previous = player.channel
        zap(direction)
        if (!hidden || !full || previous === player.channel) return
        hidePanel()
        topMessage(name.text.toString())
    }

    fun key(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) return consumed.remove(key)
        if (event.repeatCount == 0) consumed.remove(key)
        if (event.action != KeyEvent.ACTION_DOWN || key in consumed) return key in consumed
        val hidden = overlay.visibility != View.VISIBLE
        val arrow = key in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (!hidden && arrow && retry.visibility != View.VISIBLE) {
            val above = key == KeyEvent.KEYCODE_DPAD_UP && topRow.hasFocus()
            val below = key == KeyEvent.KEYCODE_DPAD_DOWN && actions.hasFocus()
            if (above || below) {
                consumed.add(key)
                hidePanel()
                return true
            }
        }
        val mapped = if (hidden && arrow) remoteAction(key) else null
        val action: (() -> Unit)? = when {
            key == KeyEvent.KEYCODE_CHANNEL_UP || key == KeyEvent.KEYCODE_MEDIA_NEXT ||
                mapped == ArrowAction.NEXT -> ({ remoteZap(1,hidden) })
            key == KeyEvent.KEYCODE_CHANNEL_DOWN || key == KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
                mapped == ArrowAction.PREVIOUS -> ({ remoteZap(-1,hidden) })
            key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || mapped == ArrowAction.PAUSE -> ({ show(); pause() })
            mapped == ArrowAction.GUIDE && player.channel?.restricted == false -> ({ player.channel?.let(guide) })
            mapped == ArrowAction.MINI && !touring && player.channel?.restricted == false -> minimize
            hidden && (arrow || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) -> ::show
            key == KeyEvent.KEYCODE_CAPTIONS -> ::toggleCaptions
            else -> null
        }
        if (action == null) { delayHide(); return false }
        consumed.add(key)
        if (event.repeatCount == 0) action.invoke()
        return true
    }

    internal fun remoteAction(key: Int): ArrowAction {
        val fallback = when(key) {
            KeyEvent.KEYCODE_DPAD_UP -> ArrowAction.NEXT
            KeyEvent.KEYCODE_DPAD_DOWN -> ArrowAction.PREVIOUS
            else -> ArrowAction.CONTROLS
        }
        return ArrowAction.read(prefs.getString("arrow.$key", null),fallback)
    }

    private val gestures = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onFling(start: MotionEvent?, end: MotionEvent, vx: Float, vy: Float): Boolean {
            if (start == null || !full || kotlin.math.abs(vx) < a.dp(160)) return false
            if (overlay.visibility == View.VISIBLE && (start.y < a.dp(70) || start.y > bottom.top)) return false
            val dx = end.x - start.x
            if (kotlin.math.abs(dx) < a.dp(65) || kotlin.math.abs(dx) <= 1.6f * kotlin.math.abs(end.y - start.y)) return false
            zap(if (dx < 0) 1 else -1)
            return true
        }
    })
    fun touch(event: MotionEvent) { gestures.onTouchEvent(event) }

    fun focusMini(): Boolean = miniControls.getChildAt(0).requestFocus()

    fun compact(value: Boolean) {
        if (!visible || player.channel?.restricted == true) return
        mini = value
        frame.isFocusable = !value
        if (!value) miniDescription.appear(false)
        overlay.removeCallbacks(hideControls)
        miniControls.appear(value)
        miniPause.appear(value && !player.previewing)
        miniPaused.appear(value && paused)
        immersive(!value)
        if (value) { consumed.clear(); overlay.appear(false); channelHint.appear(false); positionCaptions() }
        else {
            frame.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
            // Leave the previous toolbar action behind when expanding the mini player.
            lastControl = null
            show()
            if (tv && paused && retry.visibility != View.VISIBLE) pause.requestFocus()
        }
    }

    fun positionMini(w: Int, h: Int, top: Int, bottomBar: Int, nav: Int) {
        if (!mini || w == 0 || h == 0) return
        val wide = a.resources.configuration.let { it.screenWidthDp >= 740 || (it.screenWidthDp >= 600 && it.screenHeightDp < 480) }
        val width = if (wide) minOf((w * 0.37f).toInt(), (h - top - bottomBar).coerceAtLeast(1) * 16 / 9)
            else minOf(a.dp(200), w)
        val gravity = if (wide) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        val descriptionTop = (h + width * 9 / 16) / 2 + a.dp(14)
        miniDescription.appear(wide && descriptionTop + a.dp(55) < h - bottomBar)
        if (wide) miniDescription.layoutParams = FrameLayout.LayoutParams(width, WRAP, Gravity.TOP or Gravity.END).apply {
            rightMargin = a.dp(16)
            topMargin = descriptionTop
        }
        frame.layoutParams = FrameLayout.LayoutParams(width, width * 9 / 16, gravity).apply {
            if (wide) rightMargin = a.dp(16) else bottomMargin = bottomBar + nav + a.dp(5)
        }
    }

    fun hide() {
        channelHint.removeCallbacks(fadeHint)
        channelHint.appear(false)
        consumed.clear()
        lastControl = null
        mini = false
        frame.isFocusable = true
        miniDescription.appear(false)
        miniControls.appear(false)
        miniPaused.appear(false)
        frame.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
        overlay.removeCallbacks(hideControls)
        player.close()
        frame.visibility = View.GONE
        frame.keepScreenOn = false
        immersive(false)
    }

    @Suppress("DEPRECATION")
    private fun immersive(enable: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            a.window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (enable) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
            }
        } else a.window.decorView.systemUiVisibility = if (enable)
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION else View.SYSTEM_UI_FLAG_VISIBLE
    }
}

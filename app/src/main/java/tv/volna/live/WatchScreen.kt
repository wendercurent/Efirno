package tv.volna.live

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
class WatchScreen(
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
    private val guide: (Channel) -> Unit
) {
    private val frame = FrameLayout(a)
    private val video = PlayerView(a).apply { useController = false; isFocusable = false }
    private val overlay = FrameLayout(a)
    private val identity = ChannelBadge(a, logos)
    private val live = a.text("В ЭФИРЕ", 11, Color.WHITE, true).apply {
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        padding(9, 5)
        background = a.shape(0xffda3552.toInt(), 7)
    }
    private val name = a.text("", 19, bright, true)
    private val info = a.text("", 13, muted)
    private val resolution = a.text("", 13, mint, true).apply { gravity = Gravity.CENTER }
    private val timeline = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressTintList = android.content.res.ColorStateList.valueOf(mint)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55ffffff)
    }
    private val notice = a.text("", 15, bright).apply {
        isSingleLine = false
        gravity = Gravity.CENTER
        padding(18, 12)
        background = a.shape(0xdd111926.toInt())
    }
    private val retry = a.action("Повторить") { player.channel?.let { play(it, isLiked) } }
    private val alternatives = a.action("Похожие", similar).apply {
        background = a.states(deep)
        setTextColor(mint)
    }
    private val miniButton = a.icon(R.drawable.ic_mini, "Мини-плеер", 0x990f1927.toInt(), bright, minimize)
    private val programmes = a.icon(R.drawable.ic_guide, "Программа канала", 0x990f1927.toInt()) {
        player.channel?.let(guide)
    }
    private val miniControls = a.line()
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
    private val heart = a.icon(R.drawable.ic_heart, "Избранное") { player.channel?.let(favorite) }
    private val pause = a.icon(R.drawable.ic_pause, "Пауза", mint, ink) { pause() }.apply {
        padding(14)
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), a.shape(Color.WHITE, 34, mint))
            addState(intArrayOf(android.R.attr.state_pressed), a.shape(Color.WHITE, 34))
            addState(intArrayOf(), a.shape(mint, 34))
        }
    }
    private val source = a.action("Поток", sources)
    private val qualityButton = a.action("Авто", quality)
    private val transport = a.line()
    private val bottom = a.line(true)
    private val actions = a.line()
    private var isLiked = false
    private var paused = false
    private val hideControls = Runnable { overlay.visibility = View.GONE }
    val visible get() = frame.visibility == View.VISIBLE
    val player: Playback = Playback(a, video, health, ::status, ::playing)
    var schedule = Schedule()
        set(value) {
            field = value
            refreshInfo()
        }

    fun refreshInfo() {
        val c = player.channel ?: return
        val now = System.currentTimeMillis()
        val show = schedule.current(c.id, now)
        val next = schedule.next(c.id, now)
        miniLabel.text = c.name
        miniInfo.text = if (next != null) "Далее   " + next.hours().substringBefore('–') + "  ·  " + next.title
            else show?.title ?: Labels.category(c.genres.first())
        timeline.visibility = if (show == null) View.INVISIBLE else View.VISIBLE
        timeline.progress = if (show == null) 0 else ((now - show.start) * 100 / (show.end - show.start)).toInt()
        info.isSingleLine = false
        info.maxLines = if (a.resources.configuration.screenWidthDp < 600) 2 else 1
        info.ellipsize = android.text.TextUtils.TruncateAt.END
        info.text = if (show == null) Labels.category(c.genres.first()) + "  ·  " +
            (c.regions.firstOrNull() ?: Labels.country(c.country))
        else show.hours() + "   " + show.title +
            (if (next == null || next.title == show.title || a.resources.configuration.screenWidthDp < 600) "" else "    /    Далее   " + next.title)
    }

    init {
        with(a) {
            frame.visibility = View.GONE
            frame.setBackgroundColor(Color.BLACK)
            root.addView(frame, MATCH, MATCH)
            root.addView(miniDescription, MATCH, WRAP)
            frame.addView(video, MATCH, MATCH)
            frame.addView(overlay, MATCH, MATCH)
            val top = line().apply {
                setPadding(dp(18), dp(14), dp(18), dp(28))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xf209101b.toInt(), 0x8709101b.toInt(), 0))
                place(icon(R.drawable.ic_back, "К каналам", 0x990f1927.toInt(), bright, back), dp(46), dp(46))
                place(efirnoLogo().apply { scaleType = ImageView.ScaleType.FIT_START },
                    0, dp(22), 1f, left = 14, right = 8)
                place(clock.apply {
                    textSize = 17f
                    format12Hour = "HH:mm"
                    format24Hour = "HH:mm"
                    setTextColor(bright)
                }, right = 14)
                place(programmes, dp(46), dp(46), right = 6)
                place(miniButton, dp(46), dp(46), right = 6)
                heart.background = states(0x990f1927.toInt(), 24)
                place(heart, dp(46), dp(46))
            }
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
                    }, 0, WRAP, 1f, 13, right = 8)
                    place(line(true).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        place(live)
                        place(resolution, top = 4)
                    })
                }, MATCH)
                place(timeline, MATCH, dp(4), top = 11, bottom = 10)
                transport.apply {
                    place(icon(R.drawable.ic_prev, "Предыдущий канал", 0x33ffffff) { zap(-1) }, dp(46), dp(46))
                    place(pause, dp(56), dp(56), left = 18, right = 18)
                    place(icon(R.drawable.ic_next, "Следующий канал", 0x33ffffff) { zap(1) }, dp(46), dp(46))
                }
                listOf(source to R.drawable.ic_signal, qualityButton to R.drawable.ic_tune).forEach { (v, res) ->
                    val icon = getDrawable(res)!!.mutate()
                    icon.setTint(mint)
                    icon.setBounds(0, 0, dp(20), dp(20))
                    v.setCompoundDrawables(icon, null, null, null)
                    v.compoundDrawablePadding = dp(8)
                    v.background = states(0x25ffffff, 22)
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
                place(icon(R.drawable.ic_fullscreen, "На весь экран", 0xbb0f1822.toInt(), bright, minimize), dp(44), dp(44))
                place(icon(R.drawable.ic_close, "Закрыть эфир", 0xbb0f1822.toInt(), bright, back), dp(44), dp(44), left = 5)
            }
            frame.addView(miniControls, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
            frame.isFocusable = true
            val toggle = View.OnClickListener {
                if (mini) minimize()
                else if (overlay.visibility == View.VISIBLE) overlay.visibility = View.GONE else show()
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
        info.textSize = if (compact) 12f else 14f
        notice.maxWidth = a.dp(if (compact) 300 else 440)
        val side = a.dp(if (compact) 16 else 32)
        bottom.setPadding(side, a.dp(if (compact) 32 else 65), side, a.dp(if (compact) 26 else 18))
        actions.removeAllViews()
        if (transport.parent == bottom) bottom.removeView(transport)
        if (compact) {
            bottom.addView(transport, bottom.indexOfChild(actions),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = a.dp(14) })
            actions.place(source, 0, WRAP, 1f, right = 5)
            actions.place(qualityButton, 0, WRAP, 1f, left = 5)
        } else {
            actions.place(source, a.dp(146))
            actions.place(View(a), 0, 0, 1f)
            actions.place(transport)
            actions.place(View(a), 0, 0, 1f)
            actions.place(qualityButton, a.dp(146))
        }
        if (full) {
            refreshInfo()
            if (retry.visibility == View.VISIBLE) retry.requestFocus() else pause.requestFocus()
        }
    }

    fun play(c: Channel, liked: Boolean, start: Int? = null) {
        recorded = false
        miniButton.appear(!c.restricted)
        programmes.appear(!c.restricted)
        frame.visibility = View.VISIBLE
        frame.keepScreenOn = true
        immersive(true)
        identity.bind(c)
        name.text = c.name
        live.visibility = View.INVISIBLE
        info.text = Labels.category(c.categories.first()) + "  ·  " +
            (c.regions.firstOrNull() ?: Labels.country(c.country))
        resolution.text = ""
        liked(liked)
        paused = false
        pause.setImageResource(R.drawable.ic_pause)
        pause.contentDescription = "Пауза"
        player.play(c, start)
        refreshInfo()
        show()
    }

    fun liked(value: Boolean) {
        isLiked = value
        heart.setImageResource(if (value) R.drawable.ic_liked else R.drawable.ic_heart)
        heart.setColorFilter(if (value) mint else bright)
        heart.contentDescription = if (value) "Из избранного" else "В избранное"
        delayHide()
    }

    fun updateButtons() {
        val total = player.channel?.sources?.size ?: 0
        source.text = "Поток " + (player.index + 1) + "/" + total
        qualityButton.text = if (player.limit == 0) "Авто" else "До " + player.limit + "p"
        delayHide()
    }

    private fun pause() {
        if (retry.visibility == View.VISIBLE) return
        paused = !player.pauseOrPlay()
        pause.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        live.text = if (paused) "ПАУЗА" else "В ЭФИРЕ"
        live.background = a.shape(if (paused) panel else 0xffda3552.toInt(), 7)
        pause.contentDescription = if (paused) "Продолжить" else "Пауза"
        delayHide()
    }

    private fun status(message: String, failed: Boolean) {
        if (message.isNotBlank()) live.visibility = View.INVISIBLE
        miniButton.appear(!failed && player.channel?.restricted == false)
        notice.text = message
        notice.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        alternatives.visibility = if (failed && player.channel?.restricted == false) View.VISIBLE else View.GONE
        retry.visibility = if (failed) View.VISIBLE else View.GONE
        updateButtons()
        if (failed) {
            if (mini) minimize()
            show()
            retry.requestFocus()
        }
    }

    private fun playing(height: Int) {
        if (!recorded && visible) {
            recorded = true
            player.channel?.let(viewed)
        }
        live.visibility = View.VISIBLE
        live.text = if (paused) "ПАУЗА" else "В ЭФИРЕ"
        live.background = a.shape(if (paused) panel else 0xffda3552.toInt(), 7)
        resolution.text = if (height > 0) height.toString() + "p" else ""
    }

    private fun delayHide() {
        overlay.removeCallbacks(hideControls)
        if (!paused && retry.visibility != View.VISIBLE) overlay.postDelayed(hideControls, 4500)
    }

    private fun show() {
        refreshInfo()
        if (overlay.visibility != View.VISIBLE) {
            overlay.alpha = 0f
            overlay.visibility = View.VISIBLE
            overlay.animate().alpha(1f).setDuration(150).start()
        }
        pause.requestFocus()
        delayHide()
    }

    fun key(event: KeyEvent): Boolean {
        val hidden = overlay.visibility != View.VISIBLE
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP -> { -> zap(1) }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { -> zap(-1) }
            KeyEvent.KEYCODE_DPAD_UP -> if (hidden) ({ zap(1) }) else null
            KeyEvent.KEYCODE_DPAD_DOWN -> if (hidden) ({ zap(-1) }) else null
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { -> show(); pause() }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (hidden) ({ show() }) else null
            else -> null
        }
        if (action == null) { delayHide(); return false }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) action.invoke()
        return true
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
        immersive(!value)
        if (value) overlay.appear(false)
        else {
            frame.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
            show()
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
        mini = false
        frame.isFocusable = true
        miniDescription.appear(false)
        miniControls.appear(false)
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

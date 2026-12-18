package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.CaptioningManager
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

@UnstableApi
internal fun SubtitleView.applyLook(selected: CaptionLook?, preview: Boolean = false) {
    val look = selected ?: CaptionLook()
    setApplyEmbeddedStyles(selected == null)
    if (selected == null) {
        setUserDefaultStyle()
    } else {
        val type = when (look.font) {
            1 -> Typeface.DEFAULT_BOLD
            2 -> Typeface.SERIF
            3 -> Typeface.MONOSPACE
            4 -> Typeface.create(Typeface.SANS_SERIF,Typeface.ITALIC)
            else -> Typeface.SANS_SERIF
        }
        val edge = when (look.edge) {
            1 -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            2 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            else -> CaptionStyleCompat.EDGE_TYPE_NONE
        }
        setStyle(CaptionStyleCompat(look.foregroundArgb,look.backgroundArgb,Color.TRANSPARENT,edge,look.edgeArgb,type))
    }
    val manager = context.getSystemService(CaptioningManager::class.java)
    val scale = if (selected == null && manager?.isEnabled == true) manager.fontScale else look.size / 100f
    if (preview) setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP,18f * scale)
    else setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scale,true)
}

@UnstableApi
internal fun Activity.captionAppearance(cc: Captions, backdrop: View, tv: Boolean): AlertDialog {
    val body = line(true).apply { padding(14,10) }
    val small = resources.configuration.screenWidthDp < 420
    val landscape = resources.configuration.screenHeightDp < 420
    val preview = SubtitleView(this).apply {
        setCues(listOf(Cue.Builder().setText(tr("Пример текста","Sample subtitles"))
            .setLine(.5f,Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_MIDDLE)
            .setPosition(.5f).setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE).build()))
    }
    val stage = FrameLayout(this).apply {
        background = shape(panel,14)
        clipToOutline = true
        addView(backdrop,MATCH,MATCH)
        addView(preview,MATCH,MATCH)
    }
    body.place(text(tr("Оформление субтитров","Subtitle appearance"),if (small) 18 else 20,bright,true),
        MATCH,dp(if (landscape) 32 else 40))
    body.place(stage,MATCH,dp(if (landscape) 66 else 95),top=4,bottom=8)

    val settings = line(true)
    body.place(ScrollView(this).apply { addView(settings) },MATCH,WRAP,1f)
    val colours = listOf(tr("Белый","White"),tr("Жёлтый","Yellow"),tr("Мятный","Mint"),tr("Голубой","Sky blue"),
        tr("Зелёный","Green"),tr("Розовый","Pink"),tr("Чёрный","Black"),tr("Синий","Navy"))
    val fonts = listOf(tr("Обычный","Regular"),tr("Жирный","Bold"),tr("С засечками","Serif"),
        tr("Моно","Mono"),tr("Курсив","Italic"))
    val edges = listOf(tr("Нет","None"),tr("Обводка","Outline"),tr("Тень","Shadow"))
    var look = cc.look ?: CaptionLook()
    val redraw = mutableListOf<() -> Unit>()
    fun render() {
        preview.applyLook(cc.look,true)
        redraw.forEach { it() }
    }
    fun row(label: String, values: List<Int>, current: () -> Int,
            names: List<String>? = null, change: (Int) -> CaptionLook) {
        val item = line().apply {
            isFocusable = true
            background = states(panel,11)
            padding(10,0)
        }
        val value = text("",if (small) 13 else 15, mint,true).apply { gravity = Gravity.CENTER }
        fun step(direction: Int) {
            val index = (values.indexOf(current()) + direction + values.size) % values.size
            look = change(values[index])
            cc.changeLook(look)
            render()
        }
        fun arrow(direction: Int) = icon(R.drawable.ic_nextarrow,
            if (direction < 0) tr("Назад","Previous") else tr("Далее","Next"),0,muted) { step(direction) }.apply {
            isFocusable = false
            padding(if (small) 8 else 11)
            if (direction < 0) rotation = 180f
        }
        item.place(text(label,if (small) 13 else 15,bright).apply {
            isSingleLine = false
            maxLines = 2
        },0,WRAP,1f)
        val button = dp(if (small) 34 else 42)
        item.place(arrow(-1),button,button)
        item.place(value,dp(if (small) 92 else 124),MATCH)
        item.place(arrow(1),button,button)
        item.setOnClickListener { step(1) }
        item.setOnKeyListener { _,code,event ->
            val delta = when(code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                else -> return@setOnKeyListener false
            }
            if (event.action == KeyEvent.ACTION_DOWN) step(delta)
            true
        }
        redraw += {
            val selection = current()
            value.text = names?.get(values.indexOf(selection)) ?: "$selection%"
            if (values == CaptionLook.colours) {
                val dot = shape(selection or Color.BLACK,8,muted)
                dot.setBounds(0,0,dp(14),dp(14))
                value.setCompoundDrawables(dot,null,null,null)
                value.compoundDrawablePadding = dp(4)
            }
            item.contentDescription = label + " · " + value.text
        }
        settings.place(item,MATCH,dp(49),bottom=4)
    }
    row(tr("Размер","Size"),CaptionLook.sizes,{ look.size }) { look.copy(size=it) }
    row(tr("Шрифт","Font"),fonts.indices.toList(),{ look.font },fonts) { look.copy(font=it) }
    row(tr("Цвет текста","Text colour"),CaptionLook.colours,{ look.text },colours) { look.copy(text=it) }
    row(tr("Прозрачность текста","Text transparency"),CaptionLook.textFades,{ look.transparency }) { look.copy(transparency=it) }
    row(tr("Цвет фона","Background"),CaptionLook.colours,{ look.background },colours) { look.copy(background=it) }
    row(tr("Прозрачность фона","Background transparency"),CaptionLook.backFades,{ look.backgroundTransparency }) {
        look.copy(backgroundTransparency=it)
    }
    row(tr("Эффект","Text effect"),edges.indices.toList(),{ look.edge },edges) { look.copy(edge=it) }
    lateinit var prompt: AlertDialog
    val actions = line()
    actions.place(action(tr("Сбросить","Reset")) {
        look = CaptionLook()
        cc.changeLook(null)
        render()
    },0,dp(46),1f)
    actions.place(action(tr("Готово","Done")) { prompt.dismiss() }.apply {
        background = states(deep)
        setTextColor(mint)
    },0,dp(46),1f,left=8)
    body.place(actions,MATCH,top=8)
    render()
    prompt = panelDialog(body,520)
    if (tv) settings.post { settings.getChildAt(0).requestFocus() }
    return prompt
}

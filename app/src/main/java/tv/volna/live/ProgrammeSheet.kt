package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date

/** Keep the same rows and D-pad focus while the next source or translation arrives. */
internal class ProgrammeSheet(private val a: Activity, private val channel: Channel,
    private val reminders: () -> Set<Long>, private val at: Long, private val play: (Show?) -> Unit,
    private val load: () -> Unit, private val languages: () -> Unit, private val captions: () -> Unit,
    private val remind: (Show,Boolean) -> Unit, private val missing: () -> Set<String>) {
    val channelId get() = channel.id
    private val body = a.line(true)
    private val scroll = ScrollView(a).apply { addView(body); isFocusable = false }
    private val wide = a.resources.configuration.screenWidthDp >= 620
    private val date = SimpleDateFormat("EEEE, d MMMM",Lang.locale)
    private var expanded: Long? = null
    private var latest = Schedule()
    private var loading = false
    private lateinit var action: TextView
    private var jumpTo: Long? = null
    private lateinit var dialog: AlertDialog
    private var rendered = ""
    private var initial = true

    private fun paragraph(value: String, size: Int, color: Int, bold: Boolean = false) =
        a.text(value,size,color,bold).apply { isSingleLine = false; setLineSpacing(0f,1.08f) }

    fun show(schedule: Schedule, busy: Boolean): AlertDialog {
        val content = a.line(true).apply {
            background = a.shape(0xff0d1a29.toInt(),22)
            padding(if (wide) 18 else 12,12)
            place(a.line().apply {
                place(a.icon(R.drawable.ic_back,tr("Назад","Back")) { dialog.dismiss() },a.dp(44),a.dp(44))
                place(a.text(channel.name,if (wide) 22 else 17,bright,true),0,WRAP,1f,10, right=7)
                place(a.icon(R.drawable.ic_cc,tr("Субтитры и перевод эфира","Captions and live translation")) {
                    dialog.dismiss(); captions()
                },a.dp(44),a.dp(44),right=6)
                place(a.icon(R.drawable.ic_guide,tr("Перевод телепрограммы","Guide translation")) {
                    dialog.dismiss(); languages()
                },a.dp(44),a.dp(44))
            },MATCH,bottom=8)
            place(scroll,MATCH,0,1f)
            place(a.line().apply {
                action = a.action(tr("Обновить","Refresh")) { load() }
                place(action,0,a.dp(46),1f)
                place(a.action(tr("В эфир","Watch live")) { dialog.dismiss(); play(null) }.apply {
                    background = a.states(deep)
                    setTextColor(mint)
                },0,a.dp(46),1f,left=9)
            },MATCH,top=9)
        }
        dialog = AlertDialog.Builder(a).setView(content).create()
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(a.dp(760),a.resources.displayMetrics.widthPixels-a.dp(18)),
                (a.resources.displayMetrics.heightPixels*.88f).toInt())
        }
        refresh(schedule,busy)
        return dialog
    }

    fun refresh(schedule: Schedule, busy: Boolean) {
        if (!::dialog.isInitialized || !dialog.isShowing) return
        val now = System.currentTimeMillis()
        val rows = schedule.shows[channel.id].orEmpty().filter { it.end > now && it.start <= now + 86400000L }
        latest = schedule
        loading = busy
        val alerts = reminders()
        val needed = missing()
        if (initial && rows.isNotEmpty()) {
            expanded = rows.firstOrNull { it.onAir(at) && !it.onAir(now) }?.start
            jumpTo = expanded
        }
        val selected = rows.firstOrNull { it.start == expanded && it.start > now }
        if (selected == null) expanded = null
        val state = rows.joinToString { it.start.toString() + it.end + it.displayTitle +
            (if (it.onAir(now) || it === selected) it.description + it.translatedDescription else "") } +
            busy + now/60000 + expanded + alerts + needed
        if (state == rendered) return
        rendered = state
        if (selected != null) {
            val remove = selected.start in alerts
            action.text = if (remove) tr("Не напоминать","Cancel reminder") else tr("Напомнить","Remind me")
            action.setOnClickListener {
                remind(selected,remove)
                refresh(latest,loading)
            }
            action.setOnKeyListener { _,code,event ->
                code == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN &&
                    body.findViewWithTag<View>(selected.start)?.requestFocus() == true
            }
        } else {
            action.setOnKeyListener(null)
            action.text = if (busy) tr("Загрузка…","Loading…") else tr("Обновить","Refresh")
            action.setOnClickListener { if (!loading) load() }
        }
        val old = body.findFocus()?.tag
        val keep = scroll.scrollY
        body.removeAllViews()
        if (rows.isEmpty()) {
            body.place(paragraph(if (busy) tr("Ищем расписание…","Looking for listings…")
                else tr("Для этого канала нет программы на ближайшие сутки.","No listings for this channel in the next 24 hours."),
                16,muted),MATCH,top=14)
            return
        }
        var day = ""
        val next = rows.firstOrNull { it.start > now }
        for (s in rows) {
            val live = s.onAir(now)
            val chosen = s === selected
            val label = date.format(Date(s.start))
            if (!live && label != day) {
                val heading = if (s === next) tr("ДАЛЕЕ","UP NEXT") else tr("РАСПИСАНИЕ","SCHEDULE")
                body.place(paragraph(heading + "   ·   " + label,12,muted,true),MATCH,left=6,top=16,bottom=3)
                day = label
            }
            val row = a.line(true).apply {
                tag = s.start
                isFocusable = true
                padding(if (wide) 17 else 12,12)
                background = a.states(if (live) 0xff113938.toInt() else if (chosen) 0xff1d384b.toInt() else 0xff182738.toInt(),14)
                setOnClickListener {
                    if (s.start <= System.currentTimeMillis()) { dialog.dismiss(); play(s) }
                    else {
                        expanded = if (chosen) null else s.start
                        jumpTo = s.start
                        refresh(latest,loading)
                    }
                }
                if (live) {
                    val left = (s.end - now + 59999)/60000
                    place(a.text(tr("В ЭФИРЕ","LIVE") + "   " + s.hours() + "   ·   " +
                        tr("ещё $left мин","$left min left"),12,mint,true),MATCH)
                    place(paragraph(s.translation.ifBlank { s.original },if (wide) 23 else 19,bright,true),MATCH,top=6)
                    if (s.translation.isNotBlank() && s.translation != s.original)
                        place(paragraph(s.original,13,muted),MATCH,top=4)
                    val description = s.translatedDescription.ifBlank { s.description }
                    if (description.isNotBlank()) place(paragraph(description,14,bright),MATCH,top=8)
                    if (s.translatedDescription.isNotBlank() || s.translation.isNotBlank())
                        place(a.text("Google Translate",11,muted),MATCH,top=5)
                    place(ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal).apply {
                        progressTintList = android.content.res.ColorStateList.valueOf(mint)
                        progress = ((now-s.start)*100/(s.end-s.start)).toInt()
                    },MATCH,a.dp(6),top=10)
                } else {
                    val title = s.translation.ifBlank { s.original }
                    val time = if (s.start in alerts) "● " + s.hours() else s.hours()
                    place(a.line().apply {
                        if (wide) place(a.text(time,13,mint,true),a.dp(118))
                        place(a.line(true).apply {
                            if (!wide) place(a.text(time,12,mint,true),MATCH,bottom=4)
                            place(paragraph(title,15,bright,true),MATCH)
                            if (s.translation.isNotBlank() && s.translation != s.original && !chosen)
                                place(a.text("Google Translate",11,muted),MATCH,top=3)
                        },0,WRAP,1f)
                        place(a.text(if (chosen) "−" else "+",19,if (chosen) mint else muted),left=8)
                    },MATCH)
                    if (chosen) {
                        setOnKeyListener { _,code,event ->
                            code == KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN &&
                                action.requestFocus()
                        }
                        if (s.translation.isNotBlank() && s.translation != s.original)
                            place(paragraph(s.original,13,muted),MATCH,top=6)
                        val desc = s.translatedDescription.ifBlank { s.description }
                        place(paragraph(desc.ifBlank { tr("Источник не прислал описание.","No description from the provider.") },
                            14,if (desc.isEmpty()) muted else bright),MATCH,top=8)
                        if (s.translatedDescription.isNotBlank() || s.translation.isNotBlank())
                            place(a.text("Google Translate",11,muted),MATCH,top=5)
                        place(paragraph(if (s.start in alerts) tr("Напоминание включено","Reminder set") else
                            tr("Напомнить за 5 минут · кнопка внизу или → на пульте","5-minute reminder · use the button below or press → on the remote"),
                            12,mint),MATCH,top=8)
                    }
                }
            }
            body.place(row,MATCH,top=5)
            if (live && needed.isNotEmpty()) {
                val hint = tr("Перевести программу · скачать ","Translate guide · download ") + needed.joinToString { languageName(it) }
                body.place(a.action(hint) { dialog.dismiss(); languages() }.apply {
                    isSingleLine = false
                    tag = "languages"
                    padding(10,10)
                    setTextColor(mint)
                },MATCH,top=6)
            }
        }
        val target = old ?: if (initial) rows.firstOrNull { it.onAir(at) }?.start ?: rows.first().start else null
        initial = false
        if (target != null && !body.isInTouchMode) body.findViewWithTag<View>(target)?.requestFocus()
        val jump = jumpTo
        jumpTo = null
        if (jump != null) scroll.post {
            body.findViewWithTag<View>(jump)?.let { scroll.scrollTo(0,it.top - a.dp(6)) }
        } else if (target == null || body.isInTouchMode) scroll.post { scroll.scrollTo(0,keep) }
    }
}

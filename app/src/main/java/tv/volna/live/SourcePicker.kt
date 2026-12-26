package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.LinearLayout

private class SourceRow(
    val title: String, val detail: String = "", val tag: String = "",
    val selected: Boolean = false, val open: () -> Unit
)

private class SourceRows(private val a: Activity) : BaseAdapter() {
    var rows = emptyList<SourceRow>()
    override fun getItem(position: Int) = rows[position]
    override fun getCount() = rows.size
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        (convertView as? Cell ?: Cell()).apply { bind(getItem(position)) }

    private inner class Cell : LinearLayout(a) {
        val title = a.text("",16,bright,true)
        val detail = a.text("",13,muted)
        val tagLabel = a.text("",13,mint,true)
        init {
            gravity = android.view.Gravity.CENTER_VERTICAL
            padding(12,8)
            minimumHeight = a.dp(44)
            place(a.line(true).apply {
                place(title,MATCH)
                place(detail,MATCH,top=3)
            },0,WRAP,1f)
            place(tagLabel,left=8)
            background = a.states(panel,12,grid=true)
        }

        fun bind(row: SourceRow) {
            title.text = row.title
            title.setTextColor(if (row.selected) mint else bright)
            detail.text = row.detail
            detail.appear(row.detail.isNotEmpty())
            tagLabel.text = row.tag
            tagLabel.appear(row.tag.isNotEmpty())
            tagLabel.setTextColor(if (row.selected) mint else muted)
        }
    }
}

internal fun Activity.sourcePicker(
    options: List<SourceOption>, current: Int, automatic: Boolean,
    actions: List<Pair<String,() -> Unit>>, select: (Int?) -> Unit
): AlertDialog {
    val short = options.shortlist(current)
    val adapter = SourceRows(this)
    val list = ListView(this).apply {
        selector = ColorDrawable(Color.TRANSPARENT)
        divider = ColorDrawable(Color.TRANSPARENT)
        dividerHeight = dp(4)
        this.adapter = adapter
        setOnItemClickListener { _,_,i,_ -> adapter.getItem(i).open() }
    }
    val title = text("",20,bright,true)
    lateinit var dialog: AlertDialog
    var expanded = false
    fun showAll(all: Boolean) {
        expanded = all
        title.text = if (all) tr("Все источники","All sources") else tr("Источник эфира","Stream source")
        val rows = mutableListOf<SourceRow>()
        if (!all) {
            val note = when {
                options.size == 1 -> tr("У канала один источник","One source available")
                automatic -> tr("Выбран источник № ","Using source #") + (current + 1)
                else -> tr("Вернуть автоматический выбор","Restore automatic selection")
            }
            rows += SourceRow(tr("Автоматически","Automatic"),note,if (automatic) "✓" else "",automatic) {
                dialog.dismiss()
                select(null)
            }
        }
        for (item in if (all) options else short) {
            val active = item.index == current
            val state = when {
                active -> tr("Текущий","Current")
                item.signal == Signal.VIDEO -> SignalBadge.VIDEO.label
                item.signal == Signal.RESPONDS -> SignalBadge.RESPONDS.label
                item.signal == Signal.FAILED -> SignalBadge.FAILED.label
                else -> ""
            }
            rows += SourceRow(item.title,item.details,state,active) {
                dialog.dismiss()
                select(item.index)
            }
        }
        if (!all) {
            if (short.size < options.size)
                rows += SourceRow(tr("Все источники","All sources") + " · " + options.size,tag="›") { showAll(true) }
            for ((label, action) in actions) rows += SourceRow(label,tag="›") {
                dialog.dismiss()
                action()
            }
        }
        adapter.rows = rows
        adapter.notifyDataSetChanged()
        list.requestFocus()
        list.setSelection(if (all) current else if (automatic) 0 else 1)
    }
    val back = icon(R.drawable.ic_back,tr("Назад","Back"),0) {
        if (expanded) showAll(false) else dialog.dismiss()
    }
    val body = line(true).apply {
        padding(12)
        place(line().apply {
            place(back,dp(44),dp(44))
            place(title,0,WRAP,1f,left=8)
        },MATCH,bottom=8)
        place(list,MATCH,WRAP)
    }
    dialog = panelDialog(body,500)
    dialog.setOnKeyListener { _, key, event ->
        if (!expanded || key != KeyEvent.KEYCODE_BACK) false else {
            if (event.action == KeyEvent.ACTION_UP) showAll(false)
            true
        }
    }
    showAll(false)
    return dialog
}

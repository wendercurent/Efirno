package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.graphics.*
import android.view.*
import android.widget.*
import android.text.TextPaint
import android.text.TextUtils
import java.util.Calendar
import java.util.Date
import java.text.SimpleDateFormat
import kotlin.math.*

private const val HALF = 1800000L

/** Only visible rows and the current time window are painted. No per-cell Android views. */
private class AirGrid(private val a:Activity,private val guide:Schedule, private val compact:Boolean,
    private val detail:(Channel,Show?)->Unit, private val pick:(Channel,Show?)->Unit,
    private val more:(Channel)->Unit):View(a) {
    private val line = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val clock = SimpleDateFormat("HH:mm",Lang.locale)
    private val date = SimpleDateFormat("EEE d MMM",Lang.locale)
    private val step = a.dp(if(compact) 48 else 60)
    private val axis = a.dp(34)
    private val label get()=minOf(width/3,a.dp(if(compact) 132 else 154))
    private val span get()=HALF*(if(width<a.dp(500)) 2 else if(width<a.dp(860)) 3 else 5)
    private val visibleCount get()=maxOf(1,(height-axis)/step)
    private var rows=emptyList<Channel>()
    private var first=0
    private var row=0
    private var cursor=System.currentTimeMillis()
    private var start=cursor/HALF*HALF
    private fun x(t:Long)=label+(width-label)*(t.toFloat()/span)
    private fun list(c:Channel)=guide.shows[c.id].orEmpty()
    private fun selected()=rows.getOrNull(row)?.let { guide.current(it.id,cursor) }
    private fun update() {
        if (row<first) first=row
        if (row>=first+visibleCount) first=row-visibleCount+1
        if (cursor<start || cursor>=start+span) start=cursor/HALF*HALF
        rows.getOrNull(row)?.let {
            val show=selected()
            contentDescription=it.name+" "+(show?.displayTitle ?: "")+" "+(show?.hours() ?: "")
            detail(it,show)
        }
        invalidate()
    }
    fun set(items:List<Channel>,time:Long,channel:String?) {
        rows=items
        first=0
        row=rows.indexOfFirst { it.id==channel }.coerceAtLeast(0)
        seek(time)
    }
    fun seek(t:Long) {
        val now=System.currentTimeMillis()
        cursor=t.coerceIn(now,now+86400000L)
        start=cursor/HALF*HALF
        update()
    }
    private fun move(delta:Int) {
        val current=rows.getOrNull(row) ?: return
        val show=selected()
        val neighbour=if(delta<0) list(current).lastOrNull { it.end<=(show?.start ?: cursor) }
            else list(current).firstOrNull { it.start>=(show?.end ?: cursor+1) }
        val now=System.currentTimeMillis()
        cursor=(neighbour?.start ?: (cursor+HALF*delta)).coerceIn(now,now+86400000L)
        if (cursor<start) start=cursor/HALF*HALF
        update()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) { super.onSizeChanged(w,h,ow,oh);update() }
    private fun activate() { rows.getOrNull(row)?.let { pick(it,selected()) } }
    init {
        isFocusable=true
        isFocusableInTouchMode=true
        if (android.os.Build.VERSION.SDK_INT>=26) defaultFocusHighlightEnabled=false
        isClickable=true
        setOnClickListener { activate() }
        setOnLongClickListener { rows.getOrNull(row)?.let(more);true }
    }
    override fun onKeyDown(code:Int,event:KeyEvent):Boolean {
        when(code) {
            KeyEvent.KEYCODE_DPAD_UP -> if(row>0) row-- else return false
            KeyEvent.KEYCODE_DPAD_DOWN -> row=minOf(row+1,rows.lastIndex.coerceAtLeast(0))
            KeyEvent.KEYCODE_DPAD_LEFT -> move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(1)
            KeyEvent.KEYCODE_PAGE_DOWN -> row=minOf(row+visibleCount,rows.lastIndex.coerceAtLeast(0))
            KeyEvent.KEYCODE_PAGE_UP -> row=maxOf(row-visibleCount,0)
            else -> return super.onKeyDown(code,event)
        }
        update()
        return true
    }
    private val touch=GestureDetector(a,object:GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e:MotionEvent)=true
        override fun onSingleTapUp(e:MotionEvent):Boolean {
            if(e.y<axis) return true
            val index=first+((e.y-axis)/step).toInt()
            if(index !in rows.indices) return true
            row=index
            if (e.x<label) { update();more(rows[row]);return true }
            val t=start+((e.x-label)/(width-label).coerceAtLeast(1)*span).toLong()
            val again=selected()!=null && selected()==guide.current(rows[row].id,t) && prevTapped==row
            cursor=t
            update()
            prevTapped=row
            if(again) performClick()
            return true
        }
        override fun onLongPress(e:MotionEvent) {
            val i=first+((e.y-axis)/step).toInt()
            if(i in rows.indices) { row=i;update();performLongClick() }
        }
        override fun onScroll(e:MotionEvent?,end:MotionEvent,dx:Float,dy:Float):Boolean {
            if(rows.isEmpty()) return true
            if (abs(dy)>abs(dx)) {
                shift+=dy
                val count=(shift/step).toInt()
                if(count!=0) {
                    first=(first+count).coerceIn(0,maxOf(0,rows.size-visibleCount))
                    shift-=count*step
                    row=row.coerceIn(first,minOf(first+visibleCount-1,rows.lastIndex))
                }
            } else {
                val now=System.currentTimeMillis()/HALF*HALF
                val before=start
                start=(start+(dx*span/(width-label).coerceAtLeast(1)).toLong()).coerceIn(now,now+86400000L-span)
                cursor+=start-before
            }
            update()
            return true
        }
    })
    private var prevTapped=-1
    private var shift=0f
    override fun onTouchEvent(event:MotionEvent):Boolean=touch.onTouchEvent(event)
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        if (width<=label) return
        fun caption(text:String,left:Float,y:Float,right:Float,color:Int,size:Int,bold:Boolean=false) {
            if (right-left<a.dp(9)) return
            line.color=color
            line.textSize=a.dp(size).toFloat()
            line.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(TextUtils.ellipsize(text,line,right-left,TextUtils.TruncateAt.END).toString(),left,y,line)
        }
        val pad=a.dp(8)
        caption(date.format(Date(start)),pad.toFloat(),axis*.68f,label-4f,mint,12,true)
        var tick=(start+HALF-1)/HALF*HALF
        while(tick<start+span) {
            val l=x(tick-start)
            line.color=0x303c5d6a
            canvas.drawRect(l,0f,l+1,height.toFloat(),line)
            caption(clock.format(Date(tick)),l+pad,axis*.68f,width.toFloat(),muted,13,true)
            tick+=HALF
        }
        val now=System.currentTimeMillis()
        for(i in first until minOf(rows.size,first+visibleCount+1)) {
            val c=rows[i]
            val top=(axis+step*(i-first)).toFloat()
            val bottom=top+step-a.dp(4)
            val rad=a.dp(8).toFloat()
            line.color=if(i==row) deep else panel
            canvas.drawRoundRect(0f,top,label-4f,bottom,rad,rad,line)
            caption(c.name,pad.toFloat(),top+step*.55f,label-pad.toFloat(),if(i==row) mint else bright,14,true)
            for(slot in slots(list(c),start,start+span)) {
                val l=x(slot.from)
                val r=x(slot.until)-a.dp(2)
                if (r<=l) continue
                val selected=i==row && slot.show.onAir(cursor)
                line.color=when {
                    selected -> mint
                    slot.show.onAir(now) -> 0xff143c40.toInt()
                    else -> 0xff1a2636.toInt()
                }
                canvas.drawRoundRect(l,top,r,bottom,rad,rad,line)
                val titleColor=if(selected) ink else bright
                caption(slot.show.displayTitle,l+pad,top+step*.41f,r-pad,titleColor,14,true)
                caption(slot.show.hours(),l+pad,top+step*.75f,r-pad,if (selected) deep else muted,11)
            }
        }
        if(now in start until start+span) {
            line.color=0xffff9a73.toInt()
            val t=x(now-start)
            canvas.drawRect(t,axis*.92f,t+a.dp(1),height.toFloat(),line)
            canvas.drawCircle(t,axis*.92f,a.dp(3).toFloat(),line)
        }
        if (isAttachedToWindow) postInvalidateDelayed(30000)
    }
}

internal fun Activity.airGrid(channels: List<Channel>,guide:Schedule,compact:Boolean,anchor:String?,time:Long,
    fav:Set<String>,logos:Logos, pick:(Channel,Show?)->Unit, more:(Channel)->Unit,
    translate:(Long,String?)->Unit): AlertDialog {
    val body=line(true).apply { background=shape(if(compact) 0xf009111b.toInt() else ink,18);padding(12,9) }
    val scroll=line()
    body.place(rail(scroll),MATCH,dp(46))
    val heading=text("",16,bright,true)
    val details=text("",13,muted).apply { isSingleLine=false;maxLines=if(compact) 1 else 2 }
    val image=ImageView(this).apply { scaleType=ImageView.ScaleType.CENTER_CROP }
    val info=line(true).apply { place(heading,MATCH);place(details,MATCH,top=3) }
    val window=AlertDialog.Builder(this).setView(body).create()
    var active:Pair<Channel,Show?>?=null
    fun open(c:Channel,s:Show?) {
        if (s!=null && s.onAir(System.currentTimeMillis())) window.dismiss()
        if(s==null) more(c) else pick(c,s)
    }
    val confirm=action(tr("Смотреть","Watch")) { active?.let { open(it.first,it.second) } }
    val grid=AirGrid(this,guide,compact,{ c,s ->
        val old=active
        active=c to s
        heading.text=c.name+"   ·   "+(s?.displayTitle ?: tr("Нет программы","No listings"))
        details.text=listOfNotNull(s?.hours(),s?.category,s?.translatedDescription?.ifBlank { s.description })
            .filter { it.isNotBlank() }.joinToString("   ·   ")
        confirm.text=when { s==null -> tr("Подробнее","Details"); s.onAir(System.currentTimeMillis()) -> tr("Смотреть","Watch")
            else -> tr("Напомнить","Remind me") }
        val poster=s?.poster.orEmpty()
        if(old?.second?.poster!=poster) {
            image.tag=null;image.setImageDrawable(null)
            image.appear(!compact && !Performance.light && poster.isNotBlank())
            if(image.visibility==View.VISIBLE) logos.poster(image,poster)
        }
    },::open,more)
    body.place(grid,MATCH,0,1f)
    body.place(line().apply {
        image.appear(false)
        place(image,dp(76),dp(52),right=9)
        place(info,0,WRAP,1f)
        place(confirm,WRAP,dp(44),left=8)
    },MATCH,dp(if(compact) 52 else 74),top=4)
    val base=channels.filterNot { it.restricted }
    fun select(items:List<Channel>,at:Long) {
        if (items.none { row -> guide.shows[row.id].orEmpty().any { it.end>at && it.start<at+5400000 } }) { Toast.makeText(this,tr("Нет передач","No listings"),Toast.LENGTH_SHORT).show();return }
        grid.set(items,at,anchor)
        grid.requestFocus()
        translate(at,items.firstOrNull()?.id)
    }
    fun button(label:String,action:()->Unit) {
        scroll.place(this.action(label,action).apply { padding(12,5) },WRAP,dp(40),right=6)
    }
    fun now()=System.currentTimeMillis()
    button(tr("Сейчас","Now")) { select(base,now()) }
    button(tr("Вечер","Evening")) {
        val cal=Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,20);set(Calendar.MINUTE,0);set(Calendar.SECOND,0) }
        select(base,maxOf(now(),cal.timeInMillis))
    }
    button(tr("Завтра","Tomorrow")) {
        val cal=Calendar.getInstance().apply { add(Calendar.DATE,1);set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0) }
        select(base,cal.timeInMillis)
    }
    button(tr("Через 15 мин","Next 15 min")) {
        val soon=base.mapNotNull { c -> guide.next(c.id,now())?.let { c to it } }.filter { it.second.start<=now()+900000 }.sortedBy { it.second.start }
        select(soon.map { it.first },soon.firstOrNull()?.second?.start ?: now())
    }
    button(tr("Избранное","Favourites")) { select(base.filter { it.id in fav },now()) }
    button(tr("С переводом","Translated")) { select(base.filter { guide.current(it.id,now())?.translation?.isNotEmpty()==true },now()) }
    button(tr("Жанры","Genres")) {
        val groups=base.flatMap { c -> guide.shows[c.id].orEmpty().map { it.category } }.filter { it.isNotBlank() }.distinct().sorted()
        if(groups.isEmpty()) select(emptyList(),now())
        else AlertDialog.Builder(this).setTitle(tr("Жанр передачи","Programme genre")).setItems(groups.toTypedArray()) { _,i ->
            val list=base.mapNotNull { c -> guide.shows[c.id]?.firstOrNull { it.category==groups[i] }?.let { c to it } }.sortedBy { it.second.start }
            select(list.map { it.first },list.first().second.start)
        }.show()
    }
    button(tr("Закрыть","Close")) { window.dismiss() }
    window.show()
    window.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        val h=resources.displayMetrics.heightPixels
        setLayout((resources.displayMetrics.widthPixels*.97).toInt(),(h*if(compact) .49 else .92).toInt().coerceAtLeast(dp(186)).coerceAtMost(h))
        if(compact) { setGravity(Gravity.BOTTOM);setDimAmount(.08f) }
    }
    grid.set(base,time,anchor)
    grid.requestFocus()
    grid.post { if(window.isShowing) grid.requestFocus() }
    window.setOnKeyListener { _,key,event ->
        if (key==KeyEvent.KEYCODE_DPAD_DOWN && event.action==KeyEvent.ACTION_DOWN && !grid.hasFocus()) grid.requestFocus()
        else false
    }
    return window
}

package tv.volna.live

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.view.*
import android.widget.FrameLayout

/** A local, equirectangular map. The list underneath also covers small island states. */
internal class TravelMap(activity: Activity, visited: Set<String>, stars: Set<String>, private val detailed: Boolean = false) : View(activity) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paths = listOf(Path(),Path(),Path())
    private val borders = linkedMapOf<String,Region>()
    init {
        val clip = Region(0,0,1801,711)
        context.assets.open("world.tsv").bufferedReader().useLines { rows ->
            rows.forEach { row ->
                val code = row.substringBefore('\t')
                val path = Path()
                val points = row.substringAfter('\t').split(' ')
                path.moveTo(points[0].toFloat(),points[1].toFloat())
                for (i in 2 until points.size step 2) path.lineTo(points[i].toFloat(),points[i+1].toFloat())
                path.close()
                paths[when(code) { in stars -> 2; in visited -> 1; else -> 0 }].addPath(path)
                if (detailed) {
                    val land = Region().apply { setPath(path,clip) }
                    borders.getOrPut(code) { Region() }.op(land,Region.Op.UNION)
                }
            }
        }
        background = context.shape(0xff102334.toInt(),16)
    }
    val viewport = MapViewport()
    private val colors = intArrayOf(0xff506c83.toInt(),mint,0xffffbf70.toInt())

    override fun onSizeChanged(w: Int,h: Int,oldW: Int,oldH: Int) = viewport.resize(w,h)

    private fun countryAt(x: Float, y: Float): String? {
        val v = viewport
        if (v.scale == 0f) return null
        val mx = (900 + (x - width/2f - v.dx)/v.scale).toInt()
        val my = (355 + (y - height/2f - v.dy)/v.scale).toInt()
        return borders.entries.firstOrNull { it.value.contains(mx,my) }?.key
    }

    override fun onDraw(canvas: Canvas) {
        val scale = viewport.scale
        if (scale <= 0f) return
        canvas.save()
        canvas.translate(width/2f + viewport.dx - 900*scale,height/2f + viewport.dy - 355*scale)
        canvas.scale(scale,scale)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f/scale
        paint.color = 0xff1a3549.toInt()
        for (x in 0..1800 step 150) canvas.drawLine(x.toFloat(),0f,x.toFloat(),710f,paint)
        for (y in 0..710 step 150) canvas.drawLine(0f,y.toFloat(),1800f,y.toFloat(),paint)
        paths.forEachIndexed { index,path ->
            paint.color = colors[index]
            paint.style = Paint.Style.FILL
            canvas.drawPath(path,paint)
            paint.color = 0xff102334.toInt()
            paint.strokeWidth = 1.15f / scale
            paint.style = Paint.Style.STROKE
            canvas.drawPath(path,paint)
        }
        canvas.restore()
        if (detailed && viewport.zoom > 1f) {
            paint.style = Paint.Style.FILL
            paint.color = 0xff091421.toInt()
            canvas.drawCircle(width/2f,height/2f,context.dp(5).toFloat(),paint)
            paint.color = Color.WHITE
            canvas.drawCircle(width/2f,height/2f,context.dp(3).toFloat(),paint)
        }
    }

    fun fullScreen(a: Activity, visited: Set<String>, stars: Set<String>) {
        val dialog = Dialog(a,android.R.style.Theme_Material_NoActionBar)
        val root = a.line(true).apply { padding(10); setBackgroundColor(0xff091421.toInt()) }
        val map = TravelMap(a,visited,stars,true)
        val camera = map.viewport
        val bar = a.line()
        val percent = a.text("100%",15,mint,true).apply { gravity = Gravity.CENTER }
        val selected = a.text("",15,bright,true).apply { gravity = Gravity.CENTER }
        fun refresh(country: String? = map.countryAt(map.width/2f,map.height/2f)) {
            selected.text = country?.let { Labels.country(it) }.orEmpty()
            percent.text = (camera.zoom * 100).toInt().toString() + "%"
            map.invalidate()
        }
        fun zoom(factor: Float) { camera.zoomBy(factor); refresh() }
        val back = a.icon(R.drawable.ic_back,tr("Назад","Back")) { dialog.dismiss() }
        bar.place(back,a.dp(46),a.dp(46))
        bar.place(percent,0,WRAP,1f)
        for ((text,factor) in listOf("−" to .5f,"+" to 2f,"1×" to .1f)) {
            val control = a.action(text) { zoom(factor) }.apply {
                contentDescription = when (text) {
                    "+" -> tr("Приблизить","Zoom in")
                    "−" -> tr("Отдалить","Zoom out")
                    else -> tr("Вся карта","Fit world")
                }
                padding(4)
            }
            bar.place(control,a.dp(48),a.dp(46),left=5)
        }
        root.place(bar,MATCH,bottom=8)
        root.place(map,MATCH,0,1f)
        root.place(selected,MATCH,a.dp(23),top=3)
        val legend = a.line()
        legend.place(a.text(tr("●  Посещено","●  Visited"),14,mint,true))
        legend.place(a.text(tr("★  Избранное","★  Favourites"),14,colors.last(),true),left=16)
        root.place(legend,MATCH,top=8)
        root.place(a.text(tr("OK меняет масштаб. Двигайте карту стрелками или коснитесь страны.",
            "OK cycles zoom. Pan with arrows or tap a country."),13,muted).apply { isSingleLine = false },MATCH,top=5)
        dialog.setContentView(FrameLayout(a).apply {
            setBackgroundColor(0xff091421.toInt())
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { _,insets ->
                setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
                insets
            }
            addView(root,MATCH,MATCH)
        })
        dialog.window?.setLayout(MATCH,MATCH)
        dialog.setOnKeyListener { _,code,event ->
            val step = minOf(map.width,map.height) * 0.19f
            if (code !in listOf(KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT)) false
            else {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> camera.pan(0f,step)
                        KeyEvent.KEYCODE_DPAD_DOWN -> camera.pan(0f,-step)
                        KeyEvent.KEYCODE_DPAD_LEFT -> camera.pan(step,0f)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> camera.pan(-step,0f)
                        else -> if (event.repeatCount == 0) zoom(if (camera.zoom >= 7.99f) .1f else 2f)
                    }
                    refresh()
                }
                true
            }
        }
        val pinch = ScaleGestureDetector(a,object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                camera.zoomBy(d.scaleFactor,d.focusX,d.focusY)
                refresh()
                return true
            }
        })
        val drag = GestureDetector(a,object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, x: Float, y: Float): Boolean {
                if (!pinch.isInProgress && e2.pointerCount == 1) { camera.pan(-x,-y); refresh() }
                return true
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                refresh(map.countryAt(e.x,e.y))
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                camera.zoomBy(if (camera.zoom >= 7.99f) .1f else 2f,e.x,e.y)
                refresh()
                return true
            }
        })
        map.isFocusableInTouchMode = true
        map.contentDescription = tr("Карта мира","World map")
        map.setOnTouchListener { _,e -> pinch.onTouchEvent(e); drag.onTouchEvent(e); true }
        dialog.show()
        map.requestFocus()
        map.post {
            if (map.height > map.width) zoom(2f)
        }
    }
}

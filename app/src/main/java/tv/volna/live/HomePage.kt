package tv.volna.live

import android.app.Activity
import android.graphics.*
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

internal fun artFor(c: Channel) = when {
    "movies" in c.genres || "series" in c.genres -> 1
    "sports" in c.genres -> 3
    "culture" in c.genres || "music" in c.genres -> 2
    else -> 0
}

internal class Artwork(a: Activity, private val sheet: Bitmap, private val tile: Int,
                       private val poster: Boolean = false) : View(a) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun onDraw(canvas: Canvas) {
        val w=sheet.width/2
        val h=sheet.height/2
        val scale=maxOf(width.toFloat()/(w-4),height.toFloat()/(h-4))
        val cropWidth=(width/scale).toInt()
        val cropHeight=(height/scale).toInt()
        val x=(tile%2)*w+((w-cropWidth)*0.82f).toInt()
        val y=(tile/2)*h+((h-cropHeight)*0.42f).toInt()
        paint.shader=null
        canvas.drawBitmap(sheet, Rect(x,y,x+cropWidth,y+cropHeight),Rect(0,0,width,height),paint)
        paint.shader=if (poster) LinearGradient(0f,0f,0f,height.toFloat(),0x08070b10,0xcf080b11.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f,0f,width.toFloat(),0f,
            intArrayOf(0xf6060d15.toInt(),0xb5091118.toInt(),0x100b1118),
            floatArrayOf(0f,0.42f,0.9f),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)
    }
}

internal fun Activity.rail(body: LinearLayout) = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    isFocusable = false
    addView(body)
}

internal class HomePage(
    private val a: Activity, private val logos: Logos,
    private val open: (Channel, List<Channel>, Show?) -> Unit,
    private val menu: (Channel) -> Unit, private val browse: (Set<String>) -> Unit,
    private val see: (Shelf) -> Unit
) {
    val body = a.line(true)
    val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled=false;addView(body) }
    private val sheet by lazy { a.assets.open("programmes.png").use { BitmapFactory.decodeStream(it) } }
    fun captionBackdrop(): View = Artwork(a,sheet,0,true)
    private var slide=0
    var first: View?=null
    private var lastKey = ""
    var featured = listOf<Channel>()
        private set

    private fun block(radius: Int, click: () -> Unit) = FrameLayout(a).apply {
        isFocusable=true
        isClickable=true
        background = a.shape(panel,radius)
        clipToOutline=true
        foreground = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), a.shape(0x1257e5c4, radius, mint))
            addState(intArrayOf(android.R.attr.state_pressed), a.shape(0x3057e5c4, radius, mint))
            addState(intArrayOf(), a.shape(0, radius))
        }
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setOnClickListener { click() }
    }

    fun bind(items: Map<Shelf,List<Channel>>, guide: Schedule, now: Long, compact: Boolean, force: Boolean) = with(a) {
        val signature=items.entries.joinToString { (s,list) ->
            s.name + list.take(10).joinToString { channel ->
                val show = guide.shelf(channel,s,now)
                channel.id + show?.start + show?.displayTitle
            }
        } + compact + resources.configuration.screenWidthDp
        if (!force && signature==lastKey) return@with
        val oldY = scroll.scrollY
        val target = body.findFocus()?.tag
        val oldWidth = body.width
        lastKey=signature
        body.removeAllViews()
        body.setPadding(0,0,0,dp(22))
        val selection = items[Shelf.POPULAR].orEmpty()
        if (selection.isEmpty()) { first=null;return@with }
        val pick = listOfNotNull(items[Shelf.RECENT]?.firstOrNull { it in selection },
            selection.firstOrNull(),items[Shelf.LOCAL]?.firstOrNull(),
            items[Shelf.MOVIES]?.firstOrNull(),selection.firstOrNull { artFor(it)==0 && guide.current(it.id,now)!=null },
            selection.firstOrNull { artFor(it)==3 }) + selection.take(6)
        featured=pick.distinctBy { it.id }.take(5)
        slide=slide.coerceIn(0,featured.lastIndex)
        val banner=line()
        val heroHeight=if(compact) 194 else if(resources.configuration.screenHeightDp<480) 172 else 222
        val stage=FrameLayout(a)
        fun select(index:Int) {
            slide=(index+featured.size)%featured.size
            val c=featured[slide]
            val show=guide.current(c.id,now)
            val hero=block(22) { open(c,if (c in selection) selection else items[Shelf.RECENT].orEmpty(),show) }
            first=hero
            hero.tag="cover"
            hero.setOnLongClickListener { menu(c); true }
            hero.addView(Artwork(a,sheet,artFor(c)),MATCH,MATCH)
            if (show != null && show.poster.isNotEmpty()) {
                val poster = ImageView(a).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    foreground = android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(0xe9081018.toInt(),0x96091018.toInt(),0x05091018))
                }
                hero.addView(poster,MATCH,MATCH)
                logos.poster(poster,show.poster)
            }
            val copy = line(true).apply {
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(if(compact) 17 else 25),dp(10),dp(8),dp(10))
                val label=if(c==items[Shelf.RECENT]?.firstOrNull()) tr("СМОТРЕЛИ РАНЕЕ", "RECENTLY WATCHED") else if(c==items[Shelf.LOCAL]?.firstOrNull()) tr("РЕГИОНАЛЬНЫЙ ЭФИР", "LOCAL TV") else tr("СЕЙЧАС В ЭФИРЕ", "LIVE NOW")
                place(text("●   "+label,if(compact) 10 else 11,mint,true).apply {letterSpacing=0.1f})
                place(text(show?.displayTitle ?: c.name,if(compact) 21 else 27,bright,true).apply {
                    isSingleLine=false; maxLines=2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    typeface=Typeface.DEFAULT_BOLD
                    letterSpacing=-0.024f
                },MATCH,top=9)
                place(text(if(show==null) Labels.category(c.genres.first()) else c.name+"   ·   "+show.hours(),
                    if(compact) 12 else 14,0xffd0dbe4.toInt(),true),MATCH,top=5)
                place(text(tr("Смотреть", "Watch"),14,ink,true).apply {
                    background=shape(mint,24); padding(16,8);symbol(R.drawable.ic_play,ink,18)
                },WRAP,dp(39),top=14)
            }
            hero.addView(copy,FrameLayout.LayoutParams((dp(if(compact) 236 else 400)),MATCH))
            val oldFocus=stage.hasFocus()
            if(stage.childCount>0) stage.removeViewAt(0)
            stage.addView(hero,0,FrameLayout.LayoutParams(MATCH,MATCH))
            if (oldFocus) hero.requestFocus()
            if (oldFocus) { hero.alpha=0.6f;hero.animate().alpha(1f).setDuration(180).start() }
        }
        select(slide)
        val next = icon(R.drawable.ic_nextarrow,tr("Другая передача", "Next pick"),0x75070a10,bright) { select(slide+1) }
        stage.addView(next,FrameLayout.LayoutParams(dp(42),dp(42),Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin=dp(12); rightMargin=dp(12)
        })
        banner.place(stage,0,dp(heroHeight),1f)
        val choices = listOf("movies","sports","music","documentary","kids","series","news","travel","culture")
            .filter { id -> selection.any { id in it.genres } }
        val onSide = !compact && resources.configuration.screenWidthDp>=870 && choices.size >= 4
        if(onSide) {
            val picks=line(true)
            picks.place(text(tr("Быстрый выбор", "Quick picks"),16,bright,true),MATCH,bottom=8)
            val genres=choices.take(4)
            for(pair in genres.chunked(2)) {
                val row=line()
                for(id in pair) row.place(genreCard(id),0,MATCH,1f,right=6)
                picks.place(row,MATCH,0,1f,bottom=5)
            }
            banner.place(picks,dp(273),dp(heroHeight),left=18)
        }
        body.place(banner,MATCH,top=4)
        fun shortcuts() {
            if (onSide || choices.isEmpty()) return
            val group=line()
            choices.take(6).forEach {
                group.place(genreCard(it),dp(if(it=="documentary") 150 else 110),dp(70),right=9)
            }
            body.place(rail(group),MATCH,top=12)
        }
        var rows=0
        for ((key,values) in items) {
            if (values.isEmpty() || (key==Shelf.POPULAR && rows>0)) continue
            if (key==Shelf.RECENT && values.size==1 && values.first()==featured.first() &&
                items[Shelf.LIVE].orEmpty().isNotEmpty()) continue
            val head=line()
            head.place(text(key.title,if(compact) 18 else 20,bright,true).apply {letterSpacing=-0.018f},0,WRAP,1f)
            head.place(action(tr("Все  ›", "All  ›")) { see(key) }.apply {
                tag=key.name
                background=states(0)
                padding(10,4)
                setTextColor(mint)
                textSize=14f
            },WRAP,dp(44))
            body.place(head,MATCH,top=10,bottom=3)
            val row=line()
            for (c in values.take(9)) {
                val show=guide.shelf(c,key,now)
                val entry=block(16) { open(c,values,show) }
                entry.tag=key.name+c.id
                entry.setOnLongClickListener {menu(c);true}
                val contents=line(true).apply {
                    padding(12,10)
                    place(line().apply {
                        place(ChannelBadge(a,logos).apply {bind(c)},dp(46),dp(33))
                        place(text(c.name,13,bright,true),0,WRAP,1f,left=9)
                    }, MATCH)
                    place(text(show?.displayTitle ?: Labels.category(c.genres.first()),14,bright,true).apply {
                        isSingleLine=false;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
                        gravity=Gravity.TOP
                    },MATCH,0,1f,top=9)
                    place(text(show?.hours() ?: c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country),12,muted),MATCH)
                    place(View(a).apply {
                        val fraction=if(show==null) 0f else ((now-show.start).toFloat()/(show.end-show.start)).coerceIn(0f,1f)
                        background=android.graphics.drawable.LayerDrawable(arrayOf(
                            shape(0xff333c48.toInt(),3),android.graphics.drawable.ClipDrawable(shape(mint,3),Gravity.LEFT,1).apply {
                                level=(fraction*10000).toInt()
                            }))
                        appear(show?.onAir(now)==true)
                    },MATCH,dp(3),top=6)
                }
                entry.addView(contents,MATCH,MATCH)
                row.place(entry,dp(if(compact) 180 else 216),dp(if(compact) 126 else 137),right=10)
            }
            body.place(rail(row),MATCH)
            if(++rows==1) shortcuts()
        }
        if(target!=null) body.findViewWithTag<View>(target)?.requestFocus()
        scroll.post { if (oldY>0 && target==null && oldWidth==body.width) scroll.scrollTo(0,oldY) }
    }

    private fun genreCard(id:String) = with(a) {
        val b=block(13) {browse(setOf(id))}
        b.tag="genre"+id
        b.addView(Artwork(a,sheet,when(id) {"movies","series" -> 1; "sports" -> 3; "music" -> 2; else -> 0},true),MATCH,MATCH)
        val label=text(Labels.category(id),13,bright,true).apply {padding(10,8)}
        b.addView(label, FrameLayout.LayoutParams(MATCH,WRAP,Gravity.BOTTOM))
        b
    }
}

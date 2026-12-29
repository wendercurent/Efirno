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
                       private val poster: Boolean = false, private val columns: Int = 2) : View(a) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val destination = Rect()
    private var shade: Shader? = null
    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        if (width == 0 || height == 0) return
        val w=sheet.width/columns
        val h=sheet.height/columns
        val scale=maxOf(width.toFloat()/(w-4),height.toFloat()/(h-4))
        val cropWidth=(width/scale).toInt()
        val cropHeight=(height/scale).toInt()
        val x=(tile%columns)*w+((w-cropWidth)*0.82f).toInt()
        // Landmarks reach the top of the country tiles. Crop the foreground first.
        val y=(tile/columns)*h+if(columns==3) 2 else ((h-cropHeight)*0.42f).toInt()
        source.set(x,y,x+cropWidth,y+cropHeight)
        destination.set(0,0,width,height)
        shade=if (poster) LinearGradient(0f,0f,0f,height.toFloat(),0x08070b10,0xcf080b11.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f,0f,width.toFloat(),0f,
            intArrayOf(0xf6060d15.toInt(),0xb5091118.toInt(),0x100b1118),
            floatArrayOf(0f,0.42f,0.9f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(canvas: Canvas) {
        paint.shader=null
        canvas.drawBitmap(sheet,source,destination,paint)
        paint.shader=shade
        canvas.drawRect(destination,paint)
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
    private val menu: (Channel) -> Unit, private val world: (String?) -> Unit,
    private val browse: (Set<String>) -> Unit,
    private val see: (Shelf) -> Unit
) {
    val body = a.line(true)
    val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled=false;addView(body) }
    // Give the next shelf a focus target before DPAD reaches it. Further rows reserve
    // their height but don't allocate cards or request logos until the user scrolls.
    private val pendingRows = mutableListOf<Pair<View, () -> Unit>>()
    private fun fillNearby() {
        if (pendingRows.isEmpty() || scroll.height == 0) return
        val end = scroll.scrollY + scroll.height + a.dp(168)
        val iterator = pendingRows.iterator()
        while (iterator.hasNext()) {
            val (strip, fill) = iterator.next()
            if (!strip.isLaidOut || strip.top > end) continue
            iterator.remove()
            fill()
        }
    }
    init {
        scroll.setOnScrollChangeListener { _,_,_,_,_ -> fillNearby() }
        body.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> scroll.post { fillNearby() } }
    }
    private val sheet by lazy { a.assets.open("programmes.png").use { BitmapFactory.decodeStream(it) } }
    private val places by lazy {
        a.assets.open("countries.webp").use {
            BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {
                inSampleSize=if (Performance.light) 2 else 1
                inPreferredConfig=Bitmap.Config.RGB_565
            })
        }
    }
    // Decode the atlases on a worker before the first catalogue render.
    fun prepareArtwork() { sheet; places }
    private var worldRail: HorizontalScrollView? = null
    companion object {
        private val covers = listOf("US","IN","DE","IT","UK","SE","ES","FR","RU")
        fun worldTag(code: String?) = "world." + (code ?: "all")
    }
    fun captionBackdrop(): View = Artwork(a,sheet,0,true)
    private var fade:android.animation.ValueAnimator?=null
    private var shade=0
    fun invalidateStyle() {
        fade?.cancel()
        lastKey=""
        shade=0
        scroll.background=null
    }
    private fun tint(color:Int) {
        if (Performance.light || Performance.style!="cinema") return
        val target=Color.argb(105,Color.red(color),Color.green(color),Color.blue(color))
        fade?.cancel()
        val background=android.graphics.drawable.GradientDrawable().apply {
            orientation=android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
        }
        scroll.background=background
        fade=android.animation.ValueAnimator.ofArgb(shade,target).apply {
            duration=550
            addUpdateListener {
                shade=it.animatedValue as Int
                background.colors=intArrayOf(shade,Color.TRANSPARENT,Color.TRANSPARENT)
            }
            start()
        }
    }

    private var slide=0
    var first: View?=null
    private var lastKey = ""
    private var featured = listOf<Channel>()
    private val shelfCards = mutableListOf<Pair<View,Channel>>()

    fun visibleChannels(): List<Channel> {
        val bounds = Rect()
        if (!scroll.isShown) return emptyList()
        val visible = mutableListOf<Channel>()
        if (first?.getGlobalVisibleRect(bounds) == true) featured.getOrNull(slide)?.let { visible.add(it) }
        for ((tile,channel) in shelfCards) if (tile.getGlobalVisibleRect(bounds)) visible.add(channel)
        return visible.distinctBy { it.id }
    }

    private fun block(radius: Int, click: () -> Unit) = FrameLayout(a).apply {
        isFocusable=true
        isClickable=true
        background = a.shape(panel,radius)
        clipToOutline=true
        foreground = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), a.shape(Appearance.tint(0x12000000,100), radius, mint))
            addState(intArrayOf(android.R.attr.state_pressed), a.shape(Appearance.tint(0x30000000,100), radius, mint))
            addState(intArrayOf(), a.shape(0, radius))
        }
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setOnClickListener { click() }
    }

    fun bind(items: Map<Shelf,List<Channel>>, guide: Schedule, now: Long, compact: Boolean, force: Boolean,
             countries: List<CountryChoice>, current: String, tv: Boolean, region: String) = with(a) {
        val config = resources.configuration
        val shortTv = tv && !compact && config.screenHeightDp <= 620
        val largeType = config.fontScale > 1.12f
        val shelfButton = if (shortTv) tvActionHeight() else 44
        val gap = if (shortTv) 4 else 10
        val highlights = countries.highlights(current)
        val signature=items.entries.joinToString { (s,list) ->
            s.name + list.take(10).joinToString { channel ->
                val show = guide.shelf(channel,s,now)
                channel.id + show?.start + show?.displayTitle
            }
        } + compact + config.screenWidthDp + ":" + config.screenHeightDp + ":" + config.fontScale + ":" + (now/60000) + highlights + countries.size + current + region
        if (!force && signature==lastKey) return@with
        val oldY = scroll.scrollY
        val target = body.findFocus()?.tag
        val oldWidth = body.width
        lastKey=signature
        pendingRows.clear()
        shelfCards.clear()
        body.removeAllViews()
        body.setPadding(0,0,0,dp(22))
        val selection = items[Shelf.POPULAR].orEmpty()
        if (selection.isEmpty()) { first=null;return@with }
        val pick = listOfNotNull(items[Shelf.PICKS]?.firstOrNull(),
            items[Shelf.RECENT]?.firstOrNull { it in selection && guide.current(it.id,now) != null },
            items[Shelf.LIVE]?.firstOrNull(), items[Shelf.RECENT]?.firstOrNull { it in selection },
            selection.firstOrNull(),items[Shelf.LOCAL]?.firstOrNull(),
            items[Shelf.MOVIES]?.firstOrNull(),selection.firstOrNull { artFor(it)==0 && guide.current(it.id,now)!=null },
            selection.firstOrNull { artFor(it)==3 }) + selection.take(6)
        featured=guide.featuredChannels(pick,now)
        slide=slide.coerceIn(0,featured.lastIndex)
        val banner=line()
        val heroHeight = when {
            compact -> 210
            shortTv -> (config.screenHeightDp - 371).coerceIn(143,204) + if (largeType) 18 else 0
            Performance.style == "cinema" -> 258
            config.screenHeightDp < 480 -> 192
            else -> 238
        }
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
            if (Performance.style=="cinema") tint(when (artFor(c)%4) {
                0 -> 0xff236487.toInt()
                1 -> 0xff317465.toInt()
                2 -> 0xff633865.toInt()
                else -> 0xff7d4a3f.toInt()
            })
            if (!Performance.light && show != null && show.poster.isNotEmpty()) {
                val poster = ImageView(a).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    foreground = android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(0xe9081018.toInt(),0x96091018.toInt(),0x05091018))
                }
                hero.addView(poster,MATCH,MATCH)
                logos.poster(poster,show.poster) { image ->
                    if(first===hero && Performance.style=="cinema" && !Performance.light) {
                        var r=0; var g=0; var b=0
                        for (x in 0..7) for (y in 0..7) {
                            val p=image.getPixel(x*image.width/8,y*image.height/8)
                            r+=Color.red(p);g+=Color.green(p);b+=Color.blue(p)
                        }
                        tint(Color.rgb(r/64,g/64,b/64))
                    }
                }
            }
            val copy = line(true).apply {
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(if(compact || shortTv) 17 else 25),dp(if(shortTv) 4 else 10),dp(8),dp(if(shortTv) 8 else 10))
                val label=if(c==items[Shelf.RECENT]?.firstOrNull()) tr("СМОТРЕЛИ РАНЕЕ", "RECENTLY WATCHED") else if(c==items[Shelf.LOCAL]?.firstOrNull()) tr("РЕГИОНАЛЬНЫЙ ЭФИР", "LOCAL TV") else tr("ПРЯМОЙ ЭФИР", "LIVE TV")
                val badge = if (show == null) label else tr("В ЭФИРЕ","LIVE") + "   ·   " +
                    ((show.end - now + 59999) / 60000) + tr(" МИН ДО КОНЦА"," MIN LEFT")
                place(text("●   "+badge,if(compact || shortTv) 10 else 11,mint,true).apply {
                    letterSpacing=0.075f; background=shape(Appearance.tint(0xdd04101e.toInt(),17),9); padding(8,if(shortTv) 3 else 5)
                })
                place(text(show?.let { it.translation.ifBlank { it.original } } ?: c.name,if(compact || shortTv) 21 else 27,bright,true).apply {
                    isSingleLine=false; maxLines=if (shortTv && (largeType || heroHeight<155)) 1 else 2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    typeface=Typeface.DEFAULT_BOLD
                    letterSpacing=-0.024f
                },MATCH,top=if(shortTv) 5 else 9)
                place(text(if(show==null) Labels.category(c.genres.first()) else c.name+"   ·   "+show.hours() +
                    if (show.translation.isNotBlank()) "  ·  Google Translate" else "",
                    if(compact) 12 else if(shortTv) 13 else 14,0xffd0dbe4.toInt(),true),MATCH,top=if(shortTv) 3 else 5)
                place(text(tr("Смотреть", "Watch"),14,ink,true).apply {
                    background=shape(mint,24); padding(if(shortTv) 13 else 16,if(shortTv) 4 else 8);symbol(R.drawable.ic_play,ink,18)
                },WRAP,dp(if(shortTv) tvActionHeight() else 39),top=if(shortTv) 5 else 14)
            }
            hero.addView(copy,FrameLayout.LayoutParams(minOf(dp(if(compact) 298 else if(shortTv) 388 else 428),
                (resources.displayMetrics.widthPixels*.78f).toInt()),MATCH))
            if (show != null) {
                val bar = android.widget.ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal).apply {
                    progressTintList = android.content.res.ColorStateList.valueOf(mint)
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55ffffff)
                    progress = ((now-show.start)*100/(show.end-show.start)).toInt()
                }
                hero.addView(bar,FrameLayout.LayoutParams(MATCH,dp(5),Gravity.BOTTOM).apply {
                    leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(6)
                })
            }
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
            picks.place(text(tr("Быстрый выбор", "Quick picks"),if(shortTv) 15 else 16,bright,true),MATCH,bottom=if(shortTv) 4 else 8)
            val genres=choices.take(4)
            for(pair in genres.chunked(2)) {
                val row=line()
                for(id in pair) row.place(genreCard(id),0,MATCH,1f,right=6)
                picks.place(row,MATCH,0,1f,bottom=5)
            }
            banner.place(picks,dp(if(shortTv) 261 else 273),dp(heroHeight),left=if(shortTv) 12 else 18)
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
        val extraTextHeight=(dp(70)*(resources.configuration.fontScale-1f).coerceAtLeast(0f)).toInt()
        var rows=0
        for ((key,values) in items) {
            if (values.isEmpty() || (key==Shelf.POPULAR && rows>0)) continue
            if (key==Shelf.RECENT && values.size==1 && values.first()==featured.first() &&
                items[Shelf.LIVE].orEmpty().isNotEmpty()) continue
            val head=line()
            val heading = when {
                key == Shelf.PICKS -> tr("Для вас в эфире","On now for you")
                key == Shelf.LOCAL && region.isBlank() && current == "RU" -> tr("Регионы России","Regions of Russia")
                key == Shelf.LOCAL && region.isBlank() -> tr("Региональные каналы","Regional channels")
                else -> key.title
            }
            head.place(text(heading,if(compact || shortTv) 18 else 20,if (key == Shelf.PICKS) mint else bright,true)
                .apply {letterSpacing=-0.018f},0,WRAP,1f)
            head.place(action(tr("Все  ›", "All  ›")) { see(key) }.apply {
                tag=key.name
                background=states(0)
                padding(10,4)
                setTextColor(mint)
                textSize=14f
            },WRAP,dp(shelfButton))
            body.place(head,MATCH,top=gap,bottom=if(shortTv) 1 else 3)
            val row=line()
            val cardHeight = dp(if(compact) 126 else if(shortTv) 108 else 137)+extraTextHeight
            fun fillRow() {
                for (c in values.take(9)) {
                    val show=guide.shelf(c,key,now)
                    val entry=block(16) { open(c,values,show) }
                    shelfCards.add(entry to c)
                    entry.tag=key.name+c.id
                    entry.setOnLongClickListener {menu(c);true}
                    val contents=line(true).apply {
                        if (key == Shelf.PICKS) background = SettingsGlow(dp(16).toFloat())
                        padding(if(shortTv) 10 else 12,if(shortTv) 7 else 10)
                        place(line().apply {
                            place(ChannelBadge(a,logos).apply {bind(c)},dp(if(shortTv) 38 else 46),dp(if(shortTv) 26 else 33))
                            place(text(c.name,13,bright,true),0,WRAP,1f,left=9)
                        }, MATCH)
                        place(text(show?.displayTitle ?: Labels.category(c.genres.first()),14,bright,true).apply {
                            isSingleLine=false;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
                            gravity=Gravity.TOP
                        },MATCH,0,1f,top=if(shortTv) 4 else 9)
                        place(text(show?.hours() ?: c.regions.firstOrNull()?.let(Labels::area) ?: Labels.country(c.country),12,muted),MATCH)
                        place(View(a).apply {
                            val fraction=if(show==null) 0f else ((now-show.start).toFloat()/(show.end-show.start)).coerceIn(0f,1f)
                            background=android.graphics.drawable.LayerDrawable(arrayOf(
                                shape(0xff333c48.toInt(),3),android.graphics.drawable.ClipDrawable(shape(mint,3),Gravity.LEFT,1).apply {
                                    level=(fraction*10000).toInt()
                                }))
                            appear(show?.onAir(now)==true)
                        },MATCH,dp(3),top=if(shortTv) 4 else 6)
                    }
                    entry.addView(contents,MATCH,MATCH)
                    row.place(entry,dp(if(compact) 180 else if(shortTv) 190 else 216),cardHeight,right=10)
                }
            }
            val strip = rail(row)
            body.place(strip,MATCH,cardHeight)
            if (!tv || rows == 0 || (target as? String)?.startsWith(key.name) == true) fillRow()
            else pendingRows.add(strip to ::fillRow)
            if (++rows==1) {
                if (highlights.isNotEmpty()) worldRow(highlights,countries.size,compact,extraTextHeight,shortTv)
                shortcuts()
            }
        }
        if(target!=null) body.findViewWithTag<View>(target)?.requestFocus()
        scroll.post {
            if (oldY>0 && target==null && oldWidth==body.width) scroll.scrollTo(0,oldY)
            fillNearby()
        }
    }

    private fun worldRow(entries: List<CountryChoice>, total: Int, compact: Boolean, extraTextHeight: Int, shortTv: Boolean) = with(a) {
        val head=line()
        val tight=resources.configuration.run { screenWidthDp / fontScale < 295 }
        val all=tr("Все страны","All countries")
        val link=if(tight) tr("Все","All") else all
        head.place(text(tr("Каналы мира","World TV"),if(compact || shortTv) 18 else 20,bright,true).apply {
            isSingleLine=false
            maxLines=2
        },0,WRAP,1f)
        head.place(action("$link · $total  ›") { world(null) }.apply {
            tag=worldTag(null)
            contentDescription="$all · $total"
            background=states(0)
            padding(8,4)
            textSize=if(compact) 13f else 14f
            setTextColor(mint)
        },WRAP,dp(if(shortTv) 34 else 44))
        body.place(head,MATCH,top=if(shortTv) 4 else 10,bottom=if(shortTv) 1 else 3)
        val row=line()
        val oldX=worldRail?.scrollX ?: 0
        for ((code,count) in entries) {
            val name=Labels.compactCountry(code)
            val number=Labels.channelCount(count)
            val tile=block(15) { world(code) }
            tile.tag=worldTag(code)
            tile.contentDescription="$name · $number"
            val pos=covers.indexOf(if(code=="GB") "UK" else code)
            val photo=places
            if(pos>=0 && photo!=null) tile.addView(Artwork(a,photo,pos,true,3),MATCH,MATCH)
            else tile.addView(Artwork(a,sheet,0,true),MATCH,MATCH)
            val iso=if(code=="UK") "GB" else code
            if (iso.length==2 && iso.all { it in 'A'..'Z' }) {
                val flag=iso.map { String(Character.toChars(0x1f1e6 + (it-'A'))) }.joinToString("")
                val mark=text(flag,if(shortTv) 17 else 20)
                if (mark.paint.hasGlyph(flag)) tile.addView(mark,FrameLayout.LayoutParams(WRAP,WRAP,Gravity.TOP or Gravity.START).apply {
                    leftMargin=dp(if(compact) 11 else 14); topMargin=dp(6)
                })
            }
            val caption=line(true).apply {
                padding(if(compact || shortTv) 11 else 14,if(shortTv) 7 else 10)
                place(text(name,if(compact || shortTv) 16 else 18,Color.WHITE,true).apply {
                    isSingleLine=false
                    maxLines=2
                    setShadowLayer(5f,0f,1f,Color.BLACK)
                },MATCH)
                place(text(number,13,0xffedf6ff.toInt()).apply {
                    setShadowLayer(4f,0f,1f,Color.BLACK)
                },MATCH,top=2)
            }
            tile.addView(caption,FrameLayout.LayoutParams(MATCH,WRAP,Gravity.BOTTOM))
            row.place(tile,dp(if(compact) 176 else if(shortTv) 190 else 216),dp(if(compact || shortTv) 96 else 116)+extraTextHeight,right=10)
        }
        val strip=rail(row)
        worldRail=strip
        body.place(strip,MATCH,bottom=if(shortTv) 14 else 0)
        if(oldX>0) strip.post { if(!strip.hasFocus()) strip.scrollTo(oldX,0) }
    }

    private fun genreCard(id:String) = with(a) {
        val b=block(13) {browse(setOf(id))}
        b.tag="genre"+id
        b.addView(Artwork(a,sheet,when(id) {"movies","series" -> 1; "sports" -> 3; "music" -> 2; else -> 0},true),MATCH,MATCH)
        val label=text(Labels.category(id),if (id=="documentary") 12 else 13,bright,true).apply {padding(8,8)}
        b.addView(label, FrameLayout.LayoutParams(MATCH,WRAP,Gravity.BOTTOM))
        b
    }
}

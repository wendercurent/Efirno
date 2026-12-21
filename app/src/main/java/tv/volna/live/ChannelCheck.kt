package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.ProgressBar
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/** Manual bounded checks. Only the explicit video test starts a muted decoder. */
@UnstableApi
internal fun Activity.checkChannels(rows: List<Channel>, video: Boolean, health: StreamHealth,
                                    reception: Reception, done: () -> Unit): AlertDialog {
    val channels=rows.filterNot { it.restricted }.distinctBy { it.id }
    val main=Handler(Looper.getMainLooper())
    val meter=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=channels.size
        progressTintList=android.content.res.ColorStateList.valueOf(mint)
    }
    val label=text("",16,bright,true)
    val info=text("",14,muted).apply { isSingleLine=false }
    val view=if (video) PlayerView(this).apply { useController=false; isFocusable=false } else null
    val body=line(true).apply {
        background=shape(ink,0); padding(20)
        if (view!=null) place(view,MATCH,dp(108),bottom=8)
        place(label,MATCH)
        place(meter,MATCH,dp(7),top=10,bottom=12)
        place(info,MATCH)
    }
    val dialog=AlertDialog.Builder(this).setTitle(if (video) tr("Проверка видео","Video test") else tr("Проверка сигнала","Signal check"))
        .setView(body).setNegativeButton(tr("Остановить","Stop"),null).show()
    var engine:ExoPlayer?=null
    var i=0
    var success=0
    var failed=0
    var start=0L
    fun release() {
        val old=engine
        engine=null
        view?.player=null
        old?.release()
    }
    fun display() {
        meter.progress=i
        label.text=channels.getOrNull(i)?.name ?: tr("Готово","Done")
        info.text="$i / ${channels.size}   ·   ${100*i/channels.size.coerceAtLeast(1)}%\n"+
            (if (video) tr("Есть видео","Video found") else tr("Есть сигнал","Signal found"))+"   $success\n"+
            (if (video) tr("Нет кадра","No frame") else tr("Нет ответа","No response"))+"   $failed\n"+tr("Не подтверждено","Inconclusive")+"   ${i-success-failed}"
        if (i>=channels.size) dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text=tr("Закрыть","Close")
    }
    fun next(attempt:Int=0) {
        if (!dialog.isShowing || isDestroyed) return
        release()
        display()
        if (i>=channels.size) return
        val c=channels[i]
        if (!video) {
            val group=channels.subList(i,minOf(i+4,channels.size))
            if (group.any(health::checking)) { main.postDelayed({ next() },300);return }
            health.check(group,true) {
                if (!dialog.isShowing) return@check
                success+=group.count { health.signal(it) in listOf(Signal.RESPONDS,Signal.VIDEO) }
                failed+=group.count { health.signal(it)==Signal.FAILED }
                i+=group.size
                main.post { next() }
            }
            return
        }
        val candidates=probeCandidates(c.sources.sortedBy(health::priority))
        val s=candidates[attempt]
        val p=ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(this)
            .setDataSourceFactory(streamFactory(this,s,false,false))).build()
        engine=p
        view?.player=p
        p.volume=0f
        p.trackSelectionParameters=p.trackSelectionParameters.buildUpon().setMaxVideoSize(854,480)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build()
        start=android.os.SystemClock.elapsedRealtime()
        fun complete(ok:Boolean) {
            if (engine!==p || !dialog.isShowing) return
            main.removeCallbacksAndMessages(null)
            if (ok) {
                health.mark(s,Signal.VIDEO)
                reception.tested(c,android.os.SystemClock.elapsedRealtime()-start,p.videoSize.height)
                success++
            } else if (attempt+1<candidates.size) { next(attempt+1); return }
            else if (c.sources.size<=candidates.size) failed++
            i++
            next()
        }
        p.addListener(object:Player.Listener {
            override fun onRenderedFirstFrame() { main.post { complete(true) } }
            override fun onPlayerError(error:PlaybackException) { main.post { complete(false) } }
        })
        val media=MediaItem.Builder().setUri(s.url)
        liveMime(s.url)?.let(media::setMimeType)
        p.setMediaItem(media.build())
        p.prepare()
        p.play()
        main.postDelayed({ complete(false) },9000)
    }
    dialog.setOnDismissListener { main.removeCallbacksAndMessages(null);release();done() }
    main.post { next() }
    return dialog
}

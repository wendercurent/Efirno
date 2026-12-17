package tv.volna.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

@UnstableApi
class Playback(
    private val context: Context,
    private val view: PlayerView,
    private val health: StreamHealth,
    private val status: (String, Boolean) -> Unit,
    private val playing: (Int) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var engine: ExoPlayer? = null
    private val tried = mutableSetOf<Int>()
    private var problem = ""
    private var started = 0L
    var index = 0
        private set
    var channel: Channel? = null
        private set
    var limit = 0
        set(value) {
            field = value
            engine?.let { configure(it) }
        }
    private var rendered = false
    private var height = 0
    private val timeout = Runnable { next() }
    private val lastGood = mutableMapOf<String, String>()

    fun play(c: Channel, start: Int? = null) {
        channel = c
        tried.clear()
        started = android.os.SystemClock.elapsedRealtime()
        index = start ?: preferred(c)
        if (start == null && c.sources.size > 1 && !c.restricted) health.check(listOf(c))
        connect()
    }

    private fun preferred(c: Channel): Int {
        fun host(i: Int) = c.sources[i].url.substringAfter("://").substringBefore('/')
        val used = tried.mapTo(hashSetOf(), ::host)
        return c.sources.indices.filterNot { it in tried }.minWithOrNull(
            compareBy<Int> { health.priority(c.sources[it]) }
                .thenBy { host(it) in used }
                .thenBy { c.sources[it].url != lastGood[c.id] }
                .thenBy { !c.sources[it].url.contains("/index.m3u8") }
        ) ?: 0
    }

    private fun configure(player: ExoPlayer) {
        val max = if (limit == 0) Int.MAX_VALUE else limit
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, max).build()
    }

    private fun connect() {
        val c = channel ?: return
        release()
        val src = c.sources[index]
        tried.add(index)
        problem = "Сервер канала не ответил вовремя"
        rendered = false
        height = 0
        status((if (tried.size == 1) "Подключаемся" else "Пробуем другой источник") +
            "  ·  " + tried.size + " из " + minOf(3, c.sources.size), false)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(src.agent.ifEmpty { APP_USER_AGENT })
            .setConnectTimeoutMs(4000)
            .setReadTimeoutMs(5500)
            .setAllowCrossProtocolRedirects(true)
        if (src.referer.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to src.referer))
        val media = MediaItem.Builder().setUri(src.url)
        val path = src.url.substringBefore('?').lowercase()
        if (".m3u8" in path || path.endsWith(".m3u")) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (".mpd" in path) media.setMimeType(MimeTypes.APPLICATION_MPD)
        val player = ExoPlayer.Builder(context)
            .setLoadControl(DefaultLoadControl.Builder()
                .setBufferDurationsMs(12000, 30000, 1000, 2000).build())
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
            .build()
        engine = player
        configure(player)
        view.player = player
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (engine !== player) return
                problem = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Сервер отказал в доступе к эфиру"
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Не удалось связаться с сервером канала"
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "Устройство не смогло декодировать эфир"
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Источник вернул неподдерживаемый формат"
                    else -> "Не удалось получить видео от источника"
                }
                schedule(0)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (engine !== player) return
                when (state) {
                    Player.STATE_ENDED -> { problem = "Трансляция завершилась"; schedule(0) }
                    Player.STATE_BUFFERING -> if (rendered) {
                        status("Буферизация…", false)
                        schedule(10000)
                    }
                    Player.STATE_READY -> if (rendered) accept(src)
                }
            }
            override fun onRenderedFirstFrame() {
                if (engine !== player) return
                rendered = true
                accept(src)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (engine !== player) return
                height = videoSize.height
                if (rendered) playing(height)
            }
        })
        val timeLeft = 20500L - (android.os.SystemClock.elapsedRealtime() - started)
        val firstWait = when {
            health.signal(src) == Signal.FAILED -> 5000L
            c.sources.size == 1 && health.signal(src) == Signal.UNKNOWN -> 7500L
            c.sources.size == 1 -> 10000L
            else -> 8500L
        }
        schedule(minOf(firstWait, timeLeft.coerceAtLeast(2000L)))
        player.setMediaItem(media.build())
        player.prepare()
        player.play()
    }

    private fun accept(source: Source) {
        handler.removeCallbacks(timeout)
        channel?.let { lastGood[it.id] = source.url }
        health.mark(source, Signal.VIDEO)
        status("", false)
        playing(height)
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, delay)
    }

    private fun next() {
        val c = channel ?: return
        health.mark(c.sources[index], Signal.FAILED)
        if (rendered) {
            started = android.os.SystemClock.elapsedRealtime()
            tried.clear()
            tried.add(index)
        }
        if (tried.size < minOf(3, c.sources.size) && android.os.SystemClock.elapsedRealtime() - started < 19000L) {
            index = preferred(c)
            connect()
        } else {
            release()
            val hint = when {
                c.sources.all { it.geo } -> "Возможны ограничения по стране."
                c.sources.size == 1 -> "У этого канала один источник."
                tried.size < c.sources.size -> "Другие адреса доступны в меню «Поток»."
                else -> "Все источники этого канала недоступны."
            }
            status(problem + ". " + hint, true)
        }
    }

    fun pauseOrPlay(): Boolean {
        val player = engine ?: return false
        if (player.playWhenReady) {
            player.pause()
            handler.removeCallbacks(timeout)
        } else {
            if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
            player.play()
            if (!rendered || player.playbackState != Player.STATE_READY) schedule(14000)
        }
        return player.playWhenReady
    }

    private fun release() {
        handler.removeCallbacks(timeout)
        val old = engine
        engine = null
        view.player = null
        old?.release()
    }

    fun close() {
        channel = null
        release()
    }
}

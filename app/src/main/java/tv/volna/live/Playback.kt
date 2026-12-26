package tv.volna.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

@UnstableApi
class Playback internal constructor(
    private val context: Context,
    private val view: PlayerView,
    private val health: StreamHealth,
    private val status: (String, Boolean) -> Unit,
    private val playing: (Int) -> Unit,
    internal val reception: Reception
) {
    private val handler = Handler(Looper.getMainLooper())
    private var engine: ExoPlayer? = null
    private val tried = mutableSetOf<Int>()
    private var problem = ""
    var previewing = false
        private set
    var receivedFrame = false
        private set
    private var counted = false
    private var attempts = mutableListOf<String>()
    private val assist get() = prefs.getBoolean("assist",true)
    private fun adviceText(why: Advice) = when (why) {
        Advice.ACCESS -> tr("Сервер отклонил запрос. Попробуйте другой источник.","Server denied access. Try another source.")
        Advice.UPDATE -> tr("Обновите каталог в настройках.","Refresh the catalogue in Settings.")
        Advice.FORMAT -> tr("Попробуйте другой поток с поддерживаемым форматом.","Try a stream with a supported format.")
        Advice.CERTIFICATE -> tr("Проверьте системные дату и время.","Check your system date and time.")
        Advice.LOAD -> tr("Попробуйте стабильный буфер или качество 480p.","Try stable buffering or 480p.")
        Advice.RETRY -> tr("Повторите позже или выберите похожий канал.","Retry later or choose a similar channel.")
    }
    private var suggestion = Advice.RETRY
    private val silentFrame = Runnable {
        val player=engine ?: return@Runnable
        if (!receivedFrame && player.isPlaying && player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
            problem=tr("Есть звук, но изображение не появилось","Audio is playing without a picture")
            suggestion=Advice.FORMAT
        }
    }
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
    private val prefs = context.getSharedPreferences("volna",0)
    internal val journey = Journey(context)
    internal val bufferMode get() = BufferMode.values().getOrElse(prefs.getInt("buffer",1)) { BufferMode.AUTO }
    private val selectedBuffer get() = channel?.takeIf { !it.restricted && prefs.getBoolean("remember",true) }
        ?.let { BufferMode.values().getOrNull(prefs.getInt("buffer."+it.id,-1)) }
    private val currentMode get() = selectedBuffer ?: bufferMode
    internal val smart get() = selectedBuffer == null && bufferMode == BufferMode.AUTO && prefs.getBoolean("buffer.smart",!prefs.contains("buffer"))
    private var activeBuffer = BufferMode.AUTO
    private var stallCount = 0
    private var initial = 0L
    private var startup = 0L
    private var stalled = false
    private var transient = true
    private var waitingSince = 0L
    private var softLimit = 0
    private var modern = false
    private var protocol = ""
    var touring = false
    private val stable = Runnable {
        val c = channel
        if (rendered && !previewing && engine?.isPlaying == true && c != null && !c.restricted) {
            val src = c.sources[index]
            reception.stable(src,startup)
            if (!counted) {
                reception.save(c,true,startup,height)
                counted=true
            }
            lastGood.edit().putString(c.id,src.url.hashCode().toString()).apply()
        }
    }
    private val visited = Runnable { if (touring && engine?.isPlaying == true) channel?.let(journey::watch) }
    private val lastGood = context.getSharedPreferences("successfulSources", 0)
    val captions = Captions(context, view).also { cc ->
        cc.onEvidence = { channel?.let(reception::confirm) }
    }
    fun setQuality(value: Int) {
        val c = channel
        val key = if (c != null && !c.restricted && prefs.getBoolean("remember",true)) "limit."+c.id else "limit"
        if (c?.restricted != true) prefs.edit().putInt(key,value).apply()
        softLimit = 0
        limit = value
    }
    fun diagnostics(): String {
        val c = channel ?: return tr("Откройте канал для диагностики","Open a channel to see diagnostics")
        val src = c.sources[index]
        val player = engine
        return listOfNotNull(c.name,runCatching { java.net.URI(src.url).host }.getOrNull(),
            protocol + " · " + (if (smart) tr("Авто → ","Auto → ") else "") + activeBuffer.label,
            tr("Буферизаций · ","Rebuffers · ") + stallCount,
            player?.let { tr("В буфере ","Buffered ") + it.totalBufferedDuration / 1000 + tr(" с"," s") },
            if (height > 0) "${height}p" else null,
            if (startup > 0) tr("Текущий старт ","This startup ") + startup + tr(" мс"," ms") else null,
            if (c.restricted) null else reception.summary(src),
            if (engine == null) problem else null,
            if (engine == null) adviceText(suggestion) else if (stallCount>1) adviceText(Advice.LOAD) else null,
            attempts.takeLast(5).joinToString("\n")).filter { it.isNotBlank() }.joinToString("\n")
    }

    var manualIndex: Int? = null
        private set
    private var recovered = false
    private var stableSince = 0L
    private var behindLive = false
    private fun now() = android.os.SystemClock.elapsedRealtime()

    fun play(c: Channel, start: Int? = null, preview: Boolean = false) {
        previewing=preview
        reception.updateNetwork()
        counted=false
        attempts.clear()
        channel = c
        stallCount = 0
        waitingSince = 0
        modern = prefs.getBoolean("http.modern",true)
        softLimit = 0
        val global = prefs.getInt("limit",0)
        limit = if (c.restricted || !prefs.getBoolean("remember",true)) global else prefs.getInt("limit."+c.id,global)
        manualIndex = start
        recovered = false
        behindLive = false
        tried.clear()
        started = android.os.SystemClock.elapsedRealtime()
        index = start ?: preferred(c)
        connect()
    }

    private fun preferred(c: Channel): Int {
        val hash = if (c.restricted) null else lastGood.getString(c.id, null)
        val last = c.sources.firstOrNull { it.url.hashCode().toString() == hash }?.url
        return preferredSource(c, tried, last, limit, { if (c.restricted) 0 else reception.priority(it) }, health::signal)
    }

    fun audioOptions()=engine?.currentTracks?.groups.orEmpty().filter { it.type==C.TRACK_TYPE_AUDIO }
        .flatMap { group -> (0 until group.length).mapNotNull { i -> group.getTrackFormat(i).language } }
        .filterNot { it.isBlank() || it=="und" }.distinct()

    fun audioPreference(language:String) {
        val c=channel ?: return
        if (!c.restricted) {
            prefs.edit().putString("audio."+c.id,language).apply()
            engine?.let(::configure)
        }
    }

    private fun configure(player: ExoPlayer) {
        val max = listOf(limit,softLimit,if(previewing) 480 else 0).filter { it > 0 }.minOrNull() ?: Int.MAX_VALUE
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, max)
            .setPreferredAudioLanguage(channel?.takeIf { !it.restricted && prefs.getBoolean("remember",true) }
                ?.let { prefs.getString("audio."+it.id,null) }?.takeIf { it.isNotBlank() }).build()
    }

    private fun connect() {
        val c = channel ?: return
        val previousLimit = softLimit
        release()
        if (previousLimit > 0) {
            softLimit = previousLimit
            handler.postDelayed(restoreQuality,if (smart && stallCount >= 2) 120000 else 60000)
        }
        val src = c.sources[index]
        tried.add(index)
        problem = tr("Сервер канала не ответил вовремя", "The server timed out")
        suggestion = Advice.RETRY
        rendered = false
        receivedFrame = false
        height = 0
        stableSince = 0L
        transient = true
        stalled = false
        initial = now()
        startup = 0L
        if (recovered) status(tr("Восстанавливаем эфир…", "Reconnecting…"), false)
        else if (manualIndex != null) status(tr("Подключаемся", "Connecting") + " · " + (index + 1), false)
        else status((if (tried.size == 1) tr("Подключаемся", "Connecting") else tr("Пробуем другой источник", "Trying another source")) +
            "  ·  " + tried.size + tr(" из ", " of ") + minOf(5, c.sources.size), false)
        val metered = runCatching {
            context.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
        }.getOrDefault(true)
        val mode = if (smart && !c.restricted) {
            bufferPlan(bufferMode,reception.priority(src),stallCount,metered)
        } else currentMode
        activeBuffer = mode
        val http = streamFactory(context,src,modern,mode == BufferMode.SAFE)
        protocol = if (http is androidx.media3.datasource.DefaultHttpDataSource.Factory) "HTTP" else "HttpEngine"
        val media = MediaItem.Builder().setUri(src.url)
        if (mode.offset > 0) media.setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(mode.offset).build())
        liveMime(src.url)?.let(media::setMimeType)
        // A backup stream can lack the current subtitle rendition. Try another decoder first.
        val renderers = SpeechRenderers(context,captions.audio).setEnableDecoderFallback(true)
        val player = ExoPlayer.Builder(context,renderers)
            .setLoadControl(DefaultLoadControl.Builder()
                .setBufferDurationsMs(mode.min, mode.max, mode.start, mode.resume).build())
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
            .build()
        engine = player
        configure(player)
        view.player = player
        if (!previewing) {
            captions.forChannel(c)
            captions.attach(player)
        } else player.volume = 0f
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), !previewing)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (engine !== player) return
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && !behindLive) {
                    behindLive = true
                    player.seekToDefaultPosition()
                    player.prepare()
                    schedule(12000)
                    return
                }
                val code = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode ?: 0
                // An expired live segment can return 404 even when the master is healthy.
                transient = error.errorCode in 2000..2999 && (retryableStatus(code) ||
                    stableSince != 0L && (code == 404 || code == 410))
                suggestion = if (generateSequence<Throwable>(error) { it.cause }.any { it is javax.net.ssl.SSLException })
                    Advice.CERTIFICATE else advice(code,error.errorCode)
                problem = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "HTTP $code · " + when(code) {
                        403,401 -> tr("Доступ ограничен","Access restricted")
                        404,410 -> tr("Адрес эфира недоступен","Stream URL unavailable")
                        429 -> tr("Лимит запросов","Request limit reached")
                        else -> tr("Ошибка сервера","Server error")
                    }
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> tr("Истекло время ожидания","Network timeout")
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> tr("Не удалось связаться с сервером канала", "Could not reach the channel server")
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> tr("Устройство не смогло декодировать эфир", "This device could not decode the stream")
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> tr("Источник вернул неподдерживаемый формат", "Unsupported stream format")
                    else -> tr("Не удалось получить видео от источника", "Could not get video")
                }
                schedule(if (code == 429 || code in 500..599) 1000 else 0)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (engine !== player) return
                handler.removeCallbacks(stable)
                handler.removeCallbacks(visited)
                if (isPlaying) {
                    handler.postDelayed(stable,30000)
                    handler.removeCallbacks(silentFrame)
                    if (!rendered) handler.postDelayed(silentFrame,5500)
                    if (touring) handler.postDelayed(visited,60000)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (engine !== player) return
                when (state) {
                    Player.STATE_ENDED -> { problem = tr("Трансляция завершилась", "The stream ended"); schedule(0) }
                    Player.STATE_BUFFERING -> if (rendered && player.playWhenReady) {
                        if (!stalled) {
                            stalled = true
                            stallCount++
                            if (!c.restricted && connected()) reception.stall(src)
                            if (assist && height > 480) {
                                softLimit = if (height > 720 && (!smart || stallCount < 2)) 720 else 480
                                configure(player)
                                handler.removeCallbacks(restoreQuality)
                                handler.postDelayed(restoreQuality,if (smart && stallCount >= 2) 120000 else 60000)
                            }
                        }
                        problem = tr("Поток остановился во время загрузки", "Playback stalled while buffering")
                        status(tr("Буферизация…", "Buffering…"), false)
                        schedule(14000)
                    }
                    Player.STATE_READY -> if (rendered) accept(src)
                }
            }
            override fun onRenderedFirstFrame() {
                if (engine !== player) return
                rendered = true
                receivedFrame = true
                handler.removeCallbacks(silentFrame)
                if (player.playbackState == Player.STATE_READY) accept(src)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (engine !== player) return
                height = videoSize.height
                if (rendered) playing(height)
            }
        })
        val timeLeft = 28000L - (now() - started)
        val firstWait = when {
            manualIndex != null || recovered || c.sources.size == 1 -> 13000L
            health.signal(src) == Signal.FAILED -> 6500L
            else -> 10000L
        }
        val wait = minOf(firstWait, timeLeft.coerceAtLeast(2000L))
        schedule(wait)
        if (assist && !previewing && !c.restricted && manualIndex == null && !recovered && tried.size < minOf(5,c.sources.size)) {
            val alternative = c.sources[preferred(c)]
            fun shortenForReadyBackup() {
                if (engine !== player || rendered || !player.playWhenReady || player.playerError != null) return
                val elapsed = now() - initial
                val target = if (health.signal(src) == Signal.FAILED) 3200L else 6000L
                if (elapsed < wait && target < wait && health.signal(alternative) in listOf(Signal.RESPONDS,Signal.VIDEO)
                    && health.signal(src) !in listOf(Signal.RESPONDS,Signal.VIDEO) && player.totalBufferedDuration <= 0L)
                    handler.postDelayed({
                        // The slow source may have started buffering since the probe.
                        if (engine === player && !rendered && player.playWhenReady && player.playerError == null &&
                            player.totalBufferedDuration <= 0L && health.signal(src) !in listOf(Signal.RESPONDS,Signal.VIDEO) &&
                            health.signal(alternative) in listOf(Signal.RESPONDS,Signal.VIDEO)) schedule(0)
                    },(target - elapsed).coerceAtLeast(0L))
            }
            handler.postDelayed({
                if (engine === player && !rendered && player.playWhenReady && player.playerError == null) {
                    if (!metered && health.signal(alternative) == Signal.UNKNOWN && player.totalBufferedDuration <= 0L)
                        health.checkBackup(c,alternative,::shortenForReadyBackup)
                    shortenForReadyBackup()
                }
            },1400)
        }
        player.setMediaItem(media.build())
        player.prepare()
        player.play()
    }

    private fun accept(source: Source) {
        handler.removeCallbacks(timeout)
        health.cancelBackup()
        if (stableSince == 0L || stalled) stableSince = now()
        if (startup == 0L) startup = now() - initial
        waitingSince = 0
        stalled = false
        health.mark(source, Signal.VIDEO)
        status("", false)
        playing(height)
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, delay)
    }

    private val restoreQuality = Runnable { softLimit = 0; engine?.let(::configure) }
    private fun connected() = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork != null
    }.getOrDefault(true)
    private fun next() {
        val c = channel ?: return
        if (!connected()) {
            if (waitingSince == 0L) waitingSince = now()
            if (now() - waitingSince < 60000) {
                release()
                status(tr("Нет сети · ждём подключения…","Offline · waiting for connection…"),false)
                schedule(2000)
                return
            }
            status(tr("Сеть недоступна. Проверьте подключение и повторите.","Offline. Check your connection and retry."),true)
            return
        }
        if (waitingSince != 0L) {
            waitingSince = 0L
            tried.clear()
            started = now()
            recovered = false
            connect()
            return
        }
        // Watching a healthy stream must not spend the fallback time budget.
        if (stableSince != 0L) started = now()
        if (stableSince != 0L && now() - stableSince > 30000L) {
            tried.clear()
            tried.add(index)
            recovered = false
            behindLive = false
        }
        if (!stalled && !c.restricted) reception.stall(c.sources[index])
        attempts.add(tr("Источник ","Source ")+(index+1)+"  ·  "+problem)
        if (assist && reconnect(transient,recovered,stableSince != 0L,manualIndex != null || c.sources.size == 1)) {
            modern = false
            recovered = true
            started = now()
            connect()
            return
        }
        health.mark(c.sources[index], Signal.FAILED)
        if (assist && manualIndex == null && tried.size < minOf(5, c.sources.size) && now() - started < 26000L) {
            index = preferred(c)
            recovered = false
            behindLive = false
            connect()
        } else {
            release()
            val hint = when {
                manualIndex != null && c.sources.size > 1 -> tr("Выберите «Автоматически» в меню «Источник».", "Select Automatic in Source.")
                c.sources.all { it.geo } -> tr("Возможны ограничения по стране.", "Regional restrictions may apply.")
                c.sources.size == 1 -> tr("У этого канала один источник.", "This channel has only one source.")
                tried.size < c.sources.size -> tr("Другие адреса доступны в меню «Источник».", "Other sources are available under Source.")
                else -> tr("Все источники этого канала недоступны.", "All sources are unavailable.")
            }
            if (!previewing && !c.restricted) reception.save(c,false,startup,height)
            status(problem + ". " + hint + "\n" + adviceText(suggestion), true)
        }
    }

    internal val resumesLive get() = engine?.isCurrentMediaItemLive == true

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
        health.cancelBackup()
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(stable)
        handler.removeCallbacks(visited)
        handler.removeCallbacks(restoreQuality)
        handler.removeCallbacks(silentFrame)
        softLimit = 0
        val old = engine
        captions.detach()
        engine = null
        view.player = null
        old?.release()
    }

    fun promote(): Boolean {
        val p=engine ?: return false
        val c=channel ?: return false
        if (!previewing || p.playerError!=null || p.playbackState==Player.STATE_ENDED) return false
        previewing=false
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true)
        p.volume=1f
        configure(p)
        captions.forChannel(c)
        captions.attach(p)
        if (p.isPlaying) { handler.removeCallbacks(stable); handler.postDelayed(stable,30000) }
        if (rendered) playing(height)
        return true
    }

    fun close() {
        previewing=false
        channel = null
        release()
        captions.forChannel(null)
        limit = prefs.getInt("limit",0)
    }
}

package tv.volna.live

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.media3.common.*
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.google.mlkit.nl.translate.Translator
import java.util.Locale

@UnstableApi
class Captions(private val context: Context, private val view: PlayerView) : Player.Listener {
    data class Track(val label: String, val group: Tracks.Group, val index: Int) {
        val format get() = group.getTrackFormat(index)
        val language get() = captionLanguage(format.language)
        val selected get() = group.isTrackSelected(index)
        fun same(other: Track?) = other != null && index == other.index &&
            group.mediaTrackGroup == other.group.mediaTrackGroup
        fun rank(wanted: String) = captionRank(language,wanted,
            format.sampleMimeType == MimeTypes.APPLICATION_CEA608 ||
                format.sampleMimeType == MimeTypes.APPLICATION_CEA708)
    }

    private val prefs = context.getSharedPreferences("volna",0)
    private val main = Handler(Looper.getMainLooper())
    private var engine: ExoPlayer? = null
    private var translation: CaptionTranslation? = null
    private var offline: Translator? = null
    private var pair = ""
    // PlayerView clears its built-in subtitles on every empty cue. Voice and delayed
    // captions use an independent overlay to preserve their own timeline.
    internal val overlay = SubtitleView(context).also {
        view.subtitleView?.visibility = View.GONE
        view.addView(it, MATCH, MATCH)
    }
    private val credit = context.text("Google Translate",11,bright).apply {
        background = context.shape(0x9909121d.toInt(),6)
        padding(6,3)
        visibility = View.GONE
        view.addView(this,android.widget.FrameLayout.LayoutParams(WRAP,WRAP,
            android.view.Gravity.END or android.view.Gravity.BOTTOM).apply {
            bottomMargin = context.dp(6)
            marginEnd = context.dp(10)
        })
    }
    private var channelKey = ""
    private fun key(base: String) = if (channelKey.isNotEmpty() && prefs.getBoolean("remember",true))
        "$base.$channelKey" else base
    private fun pref(base: String) = prefs.getString(key(base),prefs.getString(base,"")).orEmpty()
    internal var onEvidence: () -> Unit = {}
    private val models = SpeechModels.get(context)
    internal val mode get() = prefs.getInt("speech.mode",0)
    internal val log = CaptionLog()
    private var detected: SpeechModel? = null
    private var attempted = false
    internal var detection = ""
        private set
    internal val selectedModel get() = detected?.takeIf { models.installed(it) } ?: models.find(pref("speech.model")) ?: models.find(prefs.getString("speech.model",""))
    private var bitmapTrack = false
    private val useVoice get() = mode > 0 && selectedModel != null &&
        (mode == 2 || !signal.confirmed || bitmapTrack && target.isNotBlank())
    internal val from get() = captionLanguage(pref("cc.from"))
    internal val source get() = captionSource(if (useVoice && !speechFailed) selectedModel?.lang else null,
        from,active?.language ?: available().firstOrNull { it.selected }?.language)
    internal val needsText get() = bitmapTrack && !useVoice
    internal val dual get() = prefs.getBoolean("cc.dual",false)
    internal val listening get() = useVoice && !speechFailed
    internal val listeningFailed get() = speechFailed
    internal var problem = ""
        private set
    private var lines = CaptionLines()
    private var retryAt = 0L
    private val translationTimeout = Runnable { unavailable() }
    internal fun translateFrom(language: String) {
        prefs.edit().putString(key("cc.from"),language).apply()
        refreshTranslation()
    }
    internal fun refreshTranslation() {
        resetTranslation()
        update()
        translateCurrent()
    }
    private var voice = ""
    private var speechFailed = false
    private val clearSpeech = Runnable { voice = ""; update(false); translateCurrent() }
    internal val audio = SpeechAudio(context, { value ->
        if (engine != null && useVoice && enabled) {
            voice = value
            main.removeCallbacks(clearSpeech)
            main.postDelayed(clearSpeech,4200)
            update(false)
            translateCurrent()
        }
    }, { reason ->
        speechFailed = true
        notifyUser(reason)
        refreshTranslation()
    })
    internal fun forChannel(channel: Channel?) {
        val next = channel?.takeUnless { it.restricted }?.id.orEmpty()
        if (next != channelKey || next.isEmpty()) log.clear()
        channelKey = next
        enabled = prefs.getBoolean(key("cc"),prefs.getBoolean("cc",false))
    }
    internal fun refreshVoice() {
        clearDetection()
        speechFailed = false
        audio.listen(null)
        voice = ""
        resetTranslation()
        update()
        translateCurrent()
    }
    internal fun useModel(model: SpeechModel, newMode: Int) {
        clearDetection()
        attempted = engine != null
        if (model != selectedModel) {
            voice = ""
            main.removeCallbacks(clearSpeech)
        }
        prefs.edit().putString("speech.model",model.id).putString(key("speech.model"),model.id)
            .putInt("speech.mode",newMode).putBoolean("cc",true).apply()
        speechFailed = false
        select(true)
    }
    internal fun setMode(value: Int) {
        prefs.edit().putInt("speech.mode",value).apply()
        select(enabled || value > 0)
    }

    private var warned = false
    private var chosen: Track? = null
    private var active: Track? = null
    private var lastCues = emptyList<Cue>()
    private val signal = CaptionSignal()
    private val expiry = Runnable { signal.expire(); update(); translateCurrent() }
    private var enabled = prefs.getBoolean("cc",false)
    val preferred get() = captionLanguage(pref("cc.lang"))
    val target get() = captionLanguage(pref("cc.target"))
    val isEnabled get() = enabled
    val hasSignal get() = signal.confirmed || (useVoice && !speechFailed)
    val speaking get() = useVoice && !speechFailed && enabled
    var changed: () -> Unit = {}
    var notifyUser: (String) -> Unit = {}
    internal var look = CaptionLook.decode(prefs.getString("cc.appearance",null))
        private set

    internal fun changeLook(style: CaptionLook?) {
        look = style
        prefs.edit().putString("cc.appearance",style?.encode()).apply()
        overlay.applyLook(style)
    }

    fun available() = engine?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_TEXT }
        .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
            val format = group.getTrackFormat(i)
            val language = captionLanguage(format.language).takeIf { it.isNotBlank() }
                ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Lang.locale) }
            val label = listOfNotNull(language,format.label).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            Track(label.ifBlank { "CC " + (i + 1) },group,i)
        } }

    fun attach(player: ExoPlayer) {
        detach()
        engine = player
        speechFailed = false
        update()
        overlay.applyLook(look)
        // Keep the text renderer listening while CC is off. Hide the view, not the decoder:
        // otherwise the first real cue could never make the CC button appear.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,false)
            .setSelectUndeterminedTextLanguage(true)
            .setPreferredTextLanguage(preferred.ifBlank { Lang.locale.language })
            .build()
        player.addListener(this)
    }

    fun select(on: Boolean, track: Track? = null) {
        if (track != null && available().none { it.same(track) }) return
        enabled = on
        speechFailed = false
        val edit = prefs.edit().putBoolean(key("cc"),on)
        if (track != null) {
            chosen = track
            if (track.language.isNotEmpty()) edit.putString(key("cc.lang"),track.language)
        }
        edit.apply()
        if (track != null) chooseTrack()
        resetTranslation()
        update()
        if (on) translateCurrent()
    }

    fun preference(language: String) {
        prefs.edit().putString(key("cc.lang"),language).apply()
        chosen = null
        chooseTrack()
        select(true)
    }

    fun translateTo(language: String) {
        prefs.edit().putString(key("cc.target"),language).apply()
        select(enabled || language.isNotBlank())
    }

    private fun clearDetection() {
        audio.cancelIdentification()
        detected = null
        detection = ""
        attempted = false
    }

    private fun detectLanguage() {
        if (attempted || channelKey.isEmpty() || !prefs.getBoolean("speech.detect",false)) return
        val track = engine?.currentTracks?.groups?.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        val index = (0 until track.length).firstOrNull { track.isTrackSelected(it) } ?: return
        attempted = true
        val lang = captionLanguage(track.getTrackFormat(index).language)
        val available = models.list.filter { models.installed(it) }.sortedBy { it.heavy }
        val current = selectedModel
        fun use(language: String?) {
            val match = available.firstOrNull { it.lang == language }
            detected = if (current?.lang == language) current else match
            detection = when {
                language.isNullOrBlank() -> tr("Язык не определён. Оставлена выбранная модель.","Unsure of language. Keeping the selected model.")
                detected == null -> languageName(language) + tr(" · нужна модель речи"," · speech model needed")
                else -> tr("Язык речи · ","Spoken language · ") + languageName(language)
            }
            voice = ""
            notifyUser(detection)
        }
        if (lang.isNotBlank()) { use(lang); return }
        val choices = available.filter { !it.heavy && it.sampleRate == 16000 }.distinctBy { it.lang }
        if (choices.size < 2) {
            detection = tr("Без метки нужны две лёгкие модели","Two light models needed for unlabelled audio")
            return
        }
        detection = tr("Определяем язык по звуку…","Identifying speech…")
        notifyUser(detection)
        voice = ""
        audio.identify(choices) { result ->
            use(result)
            refreshTranslation()
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        chooseTrack()
        if (!attempted && enabled && listening) update()
    }

    private fun chooseTrack() {
        val player = engine ?: return
        val options = available()
        val wanted = preferred.ifBlank { Lang.locale.language }
        val best = options.firstOrNull { it.same(chosen) }
            ?: options.minByOrNull { it.rank(wanted) }
        val selected = options.firstOrNull { it.selected }
        if (active != null && active?.same(selected) != true) clearTrack()
        active = selected
        if (best == null || best.selected) return
        val override = TrackSelectionOverride(best.group.mediaTrackGroup,best.index)
        if (player.trackSelectionParameters.overrides[best.group.mediaTrackGroup] == override) return
        clearTrack()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(override).build()
    }

    override fun onCues(cueGroup: CueGroup) {
        if (engine == null) return
        val valid = cueGroup.cues.filter { it.bitmap != null || CaptionSignal.readable(it.text) }
        if (valid.isNotEmpty() && !signal.confirmed) onEvidence()
        val delay = prefs.getInt("cc.delay",0).toLong().coerceIn(0,5000)
        if (delay == 0L) receive(valid) else main.postDelayed({ receive(valid) },delay)
    }

    private fun receive(valid: List<Cue>) {
        if (engine == null) return
        if (valid.isEmpty() && !signal.displaying && useVoice) return
        lastCues = valid
        val hadSignal = signal.confirmed
        val hadContent = signal.displaying
        signal.receive(valid.isNotEmpty())
        if (signal.displaying) main.removeCallbacks(expiry)
        else if (hadContent) main.postDelayed(expiry,CaptionSignal.SILENCE_MS)
        // Keep tracking the native rendition during forced ASR without replacing
        // live speech or invalidating an outstanding translation of that speech.
        if (valid.isNotEmpty()) bitmapTrack = valid.any { it.text.isNullOrBlank() }
        if (listening) return
        update(hadSignal != signal.confirmed)
        translateCurrent()
    }

    private fun update(notify: Boolean = true) {
        val listen = engine != null && enabled && useVoice && !speechFailed
        if (listen) detectLanguage() else if (audio.identifying) clearDetection()
        // Wait for the audio language tag before warming up a possibly wrong native model.
        val waitingForTracks = !attempted && channelKey.isNotEmpty() && prefs.getBoolean("speech.detect",false)
        audio.listen(if (listen && !waitingForTracks && !audio.identifying) selectedModel else null)
        if (!listen) {
            voice = ""
            main.removeCallbacks(clearSpeech)
        }
        val value = visibleCues()
        credit.visibility = View.GONE
        overlay.visibility = if (value.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        overlay.setCues(value)
        if (notify) changed()
    }

    private fun visibleCues(): List<Cue> = when {
        !enabled -> emptyList()
        voice.isNotBlank() && speaking -> listOf(Cue.Builder().setText(voice).build())
        !speaking && signal.displaying -> lastCues
        else -> emptyList()
    }

    private fun translateCurrent() {
        val to = target
        val cues = visibleCues()
        if (channelKey.isNotEmpty() && cues.isNotEmpty() && cues.all { !it.text.isNullOrBlank() })
            log.record(cues.joinToString("\n") { it.text.toString() },"",speaking,System.currentTimeMillis())
        if (!enabled || to.isBlank() || cues.isEmpty()) {
            lines.offer("",false)
            return
        }
        if (cues.any { it.text.isNullOrBlank() }) {
            lines.offer("",false)
            explain(tr("Субтитры в виде картинок. Выберите распознавание речи.",
                "These are picture subtitles. Choose speech recognition."))
            return
        }
        val from = source
        if (from.isBlank()) {
            lines.offer("",false)
            explain(tr("Укажите язык оригинала в настройках субтитров.",
                "Set the original language in subtitle settings."))
            return
        }
        if (from == to) {
            lines.offer("",false)
            explain(tr("Языки совпадают. Показан оригинал.","Languages match. Showing the original."))
            return
        }
        if (android.os.SystemClock.elapsedRealtime() < retryAt) return
        if (pair != from + to) {
            resetTranslation()
            pair = from + to
            if (Languages.shared.supports(from,to)) {
                offline = Languages.shared.translator(from,to) ?: return unavailable()
            } else if (Build.VERSION.SDK_INT >= 31) {
                val service = CaptionTranslation(context,::unavailable)
                translation = service
                service.start(from,to)
                if (translation !== service) return
            } else return unavailable()
        }
        val text = cues.joinToString("\n") { it.text.toString() }
        val request = lines.offer(text,speaking)
        displayTranslation()
        if (request != null) submit(request)
    }

    private fun displayTranslation() {
        if (!lines.translated || !enabled || engine == null) return
        val first = visibleCues().firstOrNull() ?: return
        credit.visibility = if (offline != null) View.VISIBLE else View.GONE
        // Let the overlay lay out both lines even if a WebVTT cue specified
        // a single-line position at the bottom of the picture.
        val cue = if (dual) Cue.Builder() else first.buildUpon()
        overlay.setCues(listOf(cue.setText(lines.text(dual)).build()))
    }

    private fun submit(original: String) {
        val session = lines
        fun done(value: String) {
            if (session !== lines) return
            main.removeCallbacks(translationTimeout)
            if (value.isBlank()) return unavailable()
            problem = ""
            val next = session.complete(value)
            if (channelKey.isNotEmpty() && next == null && session.translated)
                log.record(original,value,speaking,System.currentTimeMillis())
            displayTranslation()
            if (next != null) submit(next)
        }
        main.postDelayed(translationTimeout,8000)
        val model = offline
        if (model != null) {
            model.translate(original).addOnSuccessListener { done(it) }
                .addOnFailureListener { if (session === lines) unavailable() }
        } else translation?.translate(original,::done)
    }

    private fun explain(message: String) {
        problem = message
        if (!warned) notifyUser(message)
        warned = true
    }

    private fun unavailable() {
        val missing = listOf(source,target).filter { it in Languages.codes && it !in Languages.shared.installed }
        val message = if (missing.isEmpty()) tr("Не удалось перевести. Показан оригинал.",
            "Could not translate. Showing the original.")
        else tr("Скачайте в настройках субтитров · ","Download in subtitle settings · ") +
            missing.joinToString { languageName(it) }
        val alreadyWarned = warned
        resetTranslation()
        warned = alreadyWarned
        retryAt = android.os.SystemClock.elapsedRealtime() + 15000L
        update()
        explain(message)
    }

    private fun resetTranslation() {
        main.removeCallbacks(translationTimeout)
        lines = CaptionLines()
        warned = false
        problem = ""
        retryAt = 0L
        if (Build.VERSION.SDK_INT >= 31) translation?.close()
        translation = null
        offline?.close()
        offline = null
        pair = ""
    }

    private fun clearTrack() {
        main.removeCallbacksAndMessages(null)
        active = null
        signal.clear()
        bitmapTrack = false
        voice = ""
        lastCues = emptyList()
        resetTranslation()
        update()
    }

    fun detach() {
        clearDetection()
        engine?.removeListener(this)
        engine = null
        chosen = null
        clearTrack()
    }
}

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
    internal val selectedModel get() = models.find(pref("speech.model")) ?: models.find(prefs.getString("speech.model",""))
    private val useVoice get() = mode > 0 && selectedModel != null && (mode == 2 || !signal.confirmed)
    private var voice = ""
    private var speechFailed = false
    private val clearSpeech = Runnable { voice = ""; generation++; update(false) }
    internal val audio = SpeechAudio(context, { value ->
        if (engine != null && useVoice && enabled) {
            voice = value
            generation++
            main.removeCallbacks(clearSpeech)
            main.postDelayed(clearSpeech,4200)
            update(false)
            translateCurrent()
        }
    }, { reason ->
        speechFailed = true
        notifyUser(reason)
        update()
    })
    internal fun forChannel(channel: Channel?) {
        channelKey = channel?.takeUnless { it.restricted }?.id.orEmpty()
        enabled = prefs.getBoolean(key("cc"),prefs.getBoolean("cc",false))
    }
    internal fun refreshVoice() {
        speechFailed = false
        audio.listen(null)
        voice = ""
        resetTranslation()
        update()
        translateCurrent()
    }
    internal fun useModel(model: SpeechModel, newMode: Int) {
        prefs.edit().putString("speech.model",model.id).putString(key("speech.model"),model.id)
            .putInt("speech.mode",newMode).putBoolean("cc",true).apply()
        speechFailed = false
        select(true)
    }
    internal fun setMode(value: Int) {
        prefs.edit().putInt("speech.mode",value).apply()
        if (value > 0) select(true)
        refreshVoice()
    }

    private var generation = 0
    private var warned = false
    private var chosen: Track? = null
    private var active: Track? = null
    private var lastCues = emptyList<Cue>()
    private val signal = CaptionSignal()
    private val expiry = Runnable { signal.expire(); update() }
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

    override fun onTracksChanged(tracks: Tracks) = chooseTrack()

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
        if (mode == 2 && selectedModel != null && !speechFailed) return
        generation++
        update(hadSignal != signal.confirmed)
        translateCurrent()
    }

    private fun update(notify: Boolean = true) {
        val listen = engine != null && enabled && useVoice && !speechFailed
        audio.listen(if (listen) selectedModel else null)
        if (!listen) voice = ""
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
        val token = generation
        if (!enabled || target.isBlank() || warned) return
        val cues = visibleCues()
        if (cues.isEmpty() || cues.any { it.text.isNullOrBlank() }) return
        val source = if (speaking) selectedModel?.lang else active?.language
            ?: available().firstOrNull { it.selected }?.language
        if (source.isNullOrBlank()) { unavailable(); return }
        if (source == target) return
        val original = cues.joinToString("\n") { it.text.toString() }
        fun display(result: String) {
            if (generation == token && enabled && engine != null) {
                val text = if (prefs.getBoolean("cc.dual",false)) "$original\n$result" else result
                if (offline != null) credit.visibility = View.VISIBLE
                overlay.setCues(listOf(cues.first().buildUpon().setText(text).build()))
            }
        }
        if (pair != source + target) {
            if (Build.VERSION.SDK_INT >= 31) translation?.close()
            translation = null
            offline?.close()
            offline = null
            pair = source + target
            if (Languages.shared.supports(source,target)) {
                offline = Languages.shared.translator(source,target) ?: return unavailable()
            } else if (Build.VERSION.SDK_INT >= 31) {
                val service = CaptionTranslation(context,::unavailable)
                translation = service
                service.start(source,target)
                main.postDelayed({ if (translation === service && !service.ready) unavailable() },8000)
            } else { unavailable(); return }
        }
        val model = offline
        if (model != null) model.translate(original)
            .addOnSuccessListener { display(it) }
            .addOnFailureListener { if (token == generation && offline === model) unavailable() }
        else translation?.translate(original,::display)
    }

    private fun unavailable() {
        if (warned) return
        resetTranslation()
        warned = true
        update()
        notifyUser(tr("Перевод недоступен. Оставлены исходные субтитры",
            "Translation unavailable. Showing original subtitles"))
    }

    private fun resetTranslation() {
        generation++
        warned = false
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
        voice = ""
        lastCues = emptyList()
        resetTranslation()
        update()
    }

    fun detach() {
        engine?.removeListener(this)
        engine = null
        chosen = null
        clearTrack()
    }
}

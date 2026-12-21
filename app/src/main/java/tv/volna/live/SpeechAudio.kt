package tv.volna.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Average channels and integrate consecutive samples, carrying the fractional clock across buffers. */
internal class Mono16(private val rate: Int, private val channels: Int, private val outputRate: Int = 16000) {
    private var phase = 0
    private var sum = 0L
    private var count = 0
    fun convert(buf: ByteBuffer): ShortArray {
        require(rate in 8000..384000 && channels in 1..32)
        val out = ShortArray((buf.remaining().toLong() / 2 / channels * outputRate / rate).toInt() + 1)
        var size = 0
        while (buf.remaining() >= channels * 2) {
            var sample = 0
            repeat(channels) { sample += buf.short }
            sum += sample
            count += channels
            phase += outputRate
            if (phase >= rate) {
                val value = (sum / count).toShort()
                while (phase >= rate) { out[size++] = value; phase -= rate }
                sum = 0
                count = 0
            }
        }
        return out.copyOf(size)
    }
}

@UnstableApi
internal class SpeechRenderers(context: Context, private val audio: SpeechAudio) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setAudioProcessors(arrayOf(TeeAudioProcessor(audio)))
            .build()
}

/** Media3 owns the input buffer. Never queue its reference or run inference on the playback thread. */
@UnstableApi
internal class SpeechAudio(context: Context, private val display: (String) -> Unit, private val error: (String) -> Unit)
    : TeeAudioProcessor.AudioBufferSink {
    private val store = SpeechModels.get(context)
    private val prefs = context.getSharedPreferences("volna",0)
    private val main = Handler(Looper.getMainLooper())
    private var format: Mono16? = null
    @Volatile private var current: Session? = null
    val enabled get() = current != null

    private companion object {
        // A single native model at a time, including rapid channel changes.
        val worker = Executors.newSingleThreadExecutor()
    }

    private class Sample {
        val pcm = ShortArray(16000 * 6)
        @Volatile var size = 0
    }
    @Volatile private var sample: Sample? = null
    private var classify: ((Sample) -> Unit)? = null
    val identifying get() = sample != null
    fun cancelIdentification() {
        sample = null
        classify = null
    }

    /** The worker releases the current model before trying each candidate.
     * Only the first six seconds of mono PCM are retained, in memory. */
    fun identify(candidates: List<SpeechModel>, done: (String?) -> Unit) {
        listen(null)
        val chunk = Sample()
        fun complete(result: String?) {
            if (sample !== chunk) return
            cancelIdentification()
            done(result)
        }
        classify = { captured ->
            if (sample === captured) worker.execute {
                val scores = mutableListOf<VoiceScore>()
                for (spec in candidates) {
                    if (sample !== captured) return@execute
                    val mem = store.memory()
                    if (mem.lowMemory || mem.availMem < 350000000L) break
                    if (!store.acquire(spec)) continue
                    try {
                        runCatching { score(spec,captured.pcm) }.getOrNull()?.let { scores.add(it) }
                    } finally { store.release(spec) }
                }
                if (BuildConfig.DEBUG) android.util.Log.d("SpeechProbe","Scores $scores")
                main.post { complete(bestSpeech(scores)) }
            }
        }
        sample = chunk
        main.postDelayed({ if (sample === chunk && chunk.size < chunk.pcm.size) complete(null) },20000)
        main.postDelayed({ complete(null) },45000)
    }

    private fun score(spec: SpeechModel, pcm: ShortArray): VoiceScore {
        var count = 0
        var sum = 0.0
        fun collect(data: String) {
            val words = JSONObject(data).optJSONArray("result") ?: return
            for (i in 0 until words.length()) {
                sum += words.getJSONObject(i).optDouble("conf",0.0)
                count++
            }
        }
        val model = Model(store.file(spec).absolutePath)
        try {
            val recognizer = Recognizer(model,16000f)
            try {
                recognizer.setWords(true)
                for (i in pcm.indices step 8000) {
                    val part = pcm.copyOfRange(i,minOf(pcm.size,i+8000))
                    if (recognizer.acceptWaveForm(part,part.size)) collect(recognizer.result)
                }
                collect(recognizer.finalResult)
            } finally { recognizer.close() }
        } finally { model.close() }
        return VoiceScore(spec.lang,count,if (count > 0) sum/count else 0.0)
    }

    fun listen(model: SpeechModel?) {
        if (current?.spec == model) return
        val old = current
        current = null
        if (old != null) worker.execute { old.close() }
        if (model == null) return
        val next = Session(model)
        current = next
        worker.execute { next.open() }
        main.postDelayed({
            if (current === next && next.ready && !next.received) next.fail(tr("Нет звука PCM. Проверьте вывод звука на ТВ.",
                "No PCM audio. Check TV audio output."))
        },30000)
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        format = if (encoding == C.ENCODING_PCM_16BIT && channelCount in 1..32 && sampleRateHz in 8000..384000)
            Mono16(sampleRateHz,channelCount) else null
        current?.let { session -> worker.execute { session.reset() } }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val converter = format ?: return
        val probe = sample
        if (probe != null) {
            if (probe.size == probe.pcm.size) return
            val audio = converter.convert(buffer.duplicate().order(ByteOrder.nativeOrder()))
            val length = minOf(audio.size,probe.pcm.size - probe.size)
            audio.copyInto(probe.pcm,probe.size,0,length)
            probe.size += length
            if (probe.size == probe.pcm.size) main.post { if (sample === probe) classify?.invoke(probe) }
            return
        }
        val session = current ?: return
        if (!session.ready) return
        session.received = true
        // Initial model warm-up can be slower than real time. Bound latency without
        // terminating the session because of a single CPU or GC spike.
        if (session.pending.get() >= 48000) return
        val mono = converter.convert(buffer.duplicate().order(ByteOrder.nativeOrder()))
        if (mono.isEmpty()) return
        session.pending.addAndGet(mono.size)
        worker.execute {
            try { if (session === current && session.ready) session.accept(mono) }
            finally { session.pending.addAndGet(-mono.size) }
        }
    }

    private inner class Session(val spec: SpeechModel) {
        @Volatile var ready = false
        @Volatile var received = false
        val pending = AtomicInteger()
        var slowWindows = 0
        private var leased = false
        private var model: Model? = null
        private var recognizer: Recognizer? = null
        private val narrow = if (spec.sampleRate == 8000) Mono16(16000,1,spec.sampleRate) else null
        private var elapsed = 0L
        private var samples = 0
        private var since = 0
        private var previous = ""
        fun open() {
            if (current !== this) return
            val mem = store.memory()
            if (mem.lowMemory || mem.availMem < (if (spec.heavy) 750 else 350) * 1000000L) {
                fail(tr("Мало свободной памяти для модели", "Not enough available RAM for the model"))
                return
            }
            runCatching {
                leased = store.acquire(spec)
                check(leased)
                val native = Model(store.file(spec).absolutePath)
                model = native
                recognizer = Recognizer(native,spec.sampleRate.toFloat())
                ready = true
            }.onFailure { fail(tr("Модель не запустилась на этом устройстве", "Could not start this model on this device")) }
        }
        fun reset() {
            if (current !== this) return
            recognizer?.reset()
            previous = ""
            since = 0
        }
        fun accept(mono: ShortArray) {
            val asr = recognizer ?: return
            val start = System.nanoTime()
            runCatching {
                val input = narrow?.let { converter ->
                    val buffer = ByteBuffer.allocate(mono.size*2).order(ByteOrder.nativeOrder())
                    buffer.asShortBuffer().put(mono)
                    converter.convert(buffer)
                } ?: mono
                val final = asr.acceptWaveForm(input,input.size)
                since += mono.size
                if (final || since >= 4800) {
                    since = 0
                    val text = if (final) JSONObject(asr.result).optString("text")
                        else JSONObject(asr.partialResult).optString("partial")
                    if (text.isNotBlank() && (text != previous || final)) {
                        previous = text
                        val tail = text.takeLast(112).let { if (text.length > 112) it.substringAfter(' ') else it }
                        main.post { if (current === this) display(tail) }
                    }
                    if (final) previous = ""
                }
                samples += mono.size
                elapsed += System.nanoTime() - start
                if (samples >= 160000) {
                    // Wall time consumed by recognition relative to the duration of decoded sound.
                    val percent = (elapsed / 1000L * 16000 / samples / 10000).toInt()
                    prefs.edit().putInt("speed."+spec.id,percent).apply()
                    if (BuildConfig.DEBUG) android.util.Log.d("SpeechAudio","Realtime factor $percent%")
                    slowWindows = if (percent > 120) slowWindows+1 else 0
                    if (slowWindows >= 3) fail(tr("Распознавание отстаёт. Выберите более лёгкую модель.",
                        "Recognition is lagging. Try a lighter model."))
                    samples = 0
                    elapsed = 0
                }
            }.onFailure { fail(tr("Ошибка распознавания", "Recognition failed")) }
        }
        fun fail(message: String) {
            if (BuildConfig.DEBUG) android.util.Log.w("SpeechAudio",message)
            ready = false
            main.post { if (current === this) { listen(null); error(message) } }
        }
        fun close() {
            ready = false
            recognizer?.close()
            model?.close()
            if (leased) store.release(spec)
        }
    }
}

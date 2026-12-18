package tv.volna.live

import android.annotation.TargetApi
import android.content.Context
import android.icu.util.ULocale
import android.os.CancellationSignal
import android.view.translation.*

/** Only system on-device translation is used. Never send captions to a web API. */
@TargetApi(31)
internal class CaptionTranslation(private val context: Context, private val failed: () -> Unit) {
    private var translator: Translator? = null
    val ready get() = translator != null
    private var closed = false
    private var pending: (() -> Unit)? = null
    private var signal: CancellationSignal? = null

    fun start(from: String, to: String) {
        try {
            val service = context.getSystemService(TranslationManager::class.java) ?: return failed()
            fun spec(language: String) = TranslationSpec(ULocale.forLanguageTag(language), TranslationSpec.DATA_FORMAT_TEXT)
            val pair = TranslationContext.Builder(spec(from),spec(to)).build()
            service.createOnDeviceTranslator(pair,context.mainExecutor) { result ->
                if (closed) result?.destroy()
                else if (result == null) failed()
                else {
                    translator = result
                    pending?.invoke()
                    pending = null
                }
            }
        } catch (_: RuntimeException) { failed() }
    }

    fun translate(text: String, display: (String) -> Unit) {
        if (closed) return
        val engine = translator
        if (engine == null) {
            pending = { translate(text,display) }
            return
        }
        try {
            signal?.cancel()
            val active = CancellationSignal()
            signal = active
            val request = TranslationRequest.Builder().setTranslationRequestValues(
                listOf(TranslationRequestValue.forText(text))).build()
            engine.translate(request,active,context.mainExecutor) { response ->
                if (!closed && signal === active) {
                    val value = response.translationResponseValues.get(0)?.text?.toString()
                    if (value.isNullOrBlank()) failed() else display(value)
                }
            }
        } catch (_: RuntimeException) { failed() }
    }

    fun close() {
        closed = true
        pending = null
        signal?.cancel()
        translator?.destroy()
        translator = null
    }
}

package tv.volna.live

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

internal object Lang {
    @Volatile var english = false
        private set
    val locale: Locale get() = if (english) Locale.ENGLISH else Locale.forLanguageTag("ru")

    @Suppress("DEPRECATION")
    fun configure(base: Context): Context {
        val choice = base.getSharedPreferences("volna", Context.MODE_PRIVATE).getString("language", "")
        val system = base.resources.configuration.locale.language
        english = choice == "en" || (choice.isNullOrEmpty() && system != "ru")
        // Override only language. Copying the full configuration freezes the initial
        // width and height, so dialogs can be clipped after a phone is rotated.
        return base.createConfigurationContext(Configuration().apply { setLocale(locale) })
    }
}
internal fun tr(ru: String, en: String): String = if (Lang.english) en else ru

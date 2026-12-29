package tv.volna.live

import android.app.Activity

internal enum class Accent(val key: String, private val ru: String, private val en: String,
                           val swatch: Int, val overlay: Int) {
    MINT("mint","Бирюзовый","Teal",R.color.accent_mint,R.style.AccentMint),
    SKY("sky","Голубой","Sky blue",R.color.accent_sky,R.style.AccentSky),
    IRIS("iris","Сиреневый","Lilac",R.color.accent_iris,R.style.AccentIris),
    ROSE("rose","Розовый","Rose",R.color.accent_rose,R.style.AccentRose),
    CORAL("coral","Коралловый","Coral",R.color.accent_coral,R.style.AccentCoral),
    AMBER("amber","Янтарный","Amber",R.color.accent_amber,R.style.AccentAmber),
    LIME("lime","Салатовый","Lime",R.color.accent_lime,R.style.AccentLime);

    val title get() = tr(ru,en)

    companion object {
        const val KEY = "appearance.accent"
        fun saved(key: String?) = entries.firstOrNull { it.key == key } ?: MINT
    }
}

// Tint the dark surfaces as well as the foreground, without altering brand artwork.
internal object Appearance {
    var selected = Accent.MINT
        private set
    var color = 0xff63e6c6.toInt()
        private set

    fun applyTo(activity: Activity) {
        selected = Accent.saved(activity.getSharedPreferences("volna",0).getString(Accent.KEY,null))
        color = activity.getColor(selected.swatch)
        activity.theme.applyStyle(selected.overlay,true)
    }

    fun tint(base: Int, percent: Int): Int {
        fun component(shift: Int) = ((((base ushr shift) and 255) * (100 - percent) +
            ((color ushr shift) and 255) * percent) / 100) shl shift
        return (base and 0xff000000.toInt()) or component(16) or component(8) or component(0)
    }
}

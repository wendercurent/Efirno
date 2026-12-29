package tv.volna.live

import android.graphics.*
import android.graphics.drawable.Drawable
import java.util.Random

/** Gentle, static dither keeps shallow gradients smooth on 8-bit panels.
 * The noise tile is shared by the window and the rounded heading cards. */
internal class SettingsGlow(private val radius: Float = 0f) : Drawable() {
    private companion object {
        val grain by lazy {
            val rng = Random(1347)
            val pixels = IntArray(128 * 128) {
                val v = rng.nextInt(64)
                Color.argb(12,v,v,v)
            }
            Bitmap.createBitmap(pixels,128,128,Bitmap.Config.ARGB_8888)
        }
    }
    private val base = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val noise = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val area = RectF()

    override fun onBoundsChange(bounds: Rect) {
        area.set(bounds)
        if (area.isEmpty) return
        val w = area.width()
        val h = area.height()
        base.shader = if (radius == 0f) {
            RadialGradient(area.left + w * .09f, area.top - h * .09f,
                minOf(w,h) * .99f,
                intArrayOf(Appearance.tint(0xff041323.toInt(),22),Appearance.tint(0xff09192a.toInt(),9),
                    0xff0c1825.toInt(),0xff090e17.toInt()),
                floatArrayOf(0f,.30f,.65f,1f), Shader.TileMode.CLAMP)
        } else LinearGradient(area.left,area.top,area.right,area.bottom,
            Appearance.tint(0xff051623.toInt(),24),Appearance.tint(0xff11243d.toInt(),7),Shader.TileMode.CLAMP)
    }
    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(area,radius,radius,base)
        canvas.drawRoundRect(area,radius,radius,noise)
    }
    override fun setAlpha(alpha: Int) { base.alpha = alpha; noise.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { base.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

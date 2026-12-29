package tv.volna.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import com.caverock.androidsvg.SVG
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Decode only visible logos. Recycled tiles never receive another channel's image. */
class Logos(context: Context) {
    private val app = context.applicationContext
    private val assets = app.assets.list("brands").orEmpty().toSet()
    private val directory = File(app.cacheDir, "logos").apply { mkdirs() }
    private val io = Executors.newFixedThreadPool(3)
    // A slow poster or remote logo must not delay logos shipped inside the APK.
    private val bundled = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val failed = mutableSetOf<String>()
    private val loading = mutableMapOf<String, MutableSet<ImageView>>()
    private data class Logo(val image: Bitmap, val dark: Boolean)
    private val memory = object : LruCache<String, Logo>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Logo) = value.image.byteCount
    }

    init {
        SVG.setInternalEntitiesEnabled(false)
        io.execute {
            var size = 0L
            directory.listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
                size += it.length()
                if (size > 16 * 1024 * 1024) it.delete()
            }
        }
    }

    fun bind(view: ImageView, channel: Channel) {
        val key = channel.id
        val old = view.tag as? String
        if (old != null) loading[old]?.remove(view)
        view.tag = key
        view.setImageDrawable(null)
        view.background = null
        if (channel.restricted) {
            view.background = app.shape(deep, 12)
            view.setImageDrawable(app.getDrawable(R.drawable.ic_lock)?.mutate()?.apply { setTint(mint) })
            view.scaleType = ImageView.ScaleType.CENTER
            return
        }
        memory.get(key)?.let { display(view, it); return }
        val file = key.substringBefore('@') + ".png"
        if (key in failed || (file !in assets && channel.logos.isEmpty())) return
        loading[key]?.let { it.add(view); return }
        val targets = mutableSetOf(view)
        loading[key] = targets
        ui.postDelayed({
            if (targets.isEmpty() || io.isShutdown) loading.remove(key)
            else (if (file in assets) bundled else io).execute {
                val local = if (file in assets)
                    runCatching { decode(app.assets.open("brands/" + file).use { it.readBytes() }) }.getOrNull()
                else null
                val logo = local ?: channel.logos.firstNotNullOfOrNull {
                    runCatching { fetch(it) }.getOrNull()
                }
                ui.post {
                    if (io.isShutdown) return@post
                    loading.remove(key)
                    if (logo == null) failed.add(key)
                    else {
                        memory.put(key, logo)
                        targets.filter { it.tag == key }.forEach { display(it, logo) }
                    }
                }
            }
        }, if (file in assets) 0 else 150)
    }

    private fun display(view: ImageView, logo: Logo) {
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        view.background = app.shape(if (logo.dark) Color.rgb(45, 59, 80) else Color.rgb(246, 248, 252), 12)
        view.setImageDrawable(android.graphics.drawable.BitmapDrawable(app.resources, logo.image).apply {
            isFilterBitmap = true
        })
    }

    fun trim() {
        memory.resize((if (Performance.light) 1 else if (Performance.mode==Power.FULL) 6 else 4)*1024*1024)
        if (Performance.pressure) memory.evictAll()
    }

    fun poster(view: ImageView, url: String, onImage: ((Bitmap)->Unit)? = null) {
        if (Performance.light) return
        if (!url.startsWith("https://")) return
        view.tag = url
        io.execute {
            val art = runCatching { fetch(url) }.getOrNull() ?: return@execute
            ui.post { if (view.tag == url && !Performance.light) { view.setImageBitmap(art.image); onImage?.invoke(art.image) } }
        }
    }

    private fun fetch(url: String): Logo? {
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") {
            (it.toInt() and 255).toString(16).padStart(2, '0')
        }
        val file = File(directory, key)
        if (file.isFile && System.currentTimeMillis() - file.lastModified() < 7 * 86400000L) {
            runCatching { decode(file.readBytes()) }.getOrNull()?.let { return it }
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 6500
        conn.setRequestProperty("User-Agent", APP_USER_AGENT)
        try {
            if (conn.responseCode != 200 || conn.url.protocol != "https" || conn.contentLength > 1048576) return null
            val data = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n + data.size() > 1048576) return null
                    data.write(buffer, 0, n)
                }
            }
            val bytes = data.toByteArray()
            val logo = decode(bytes) ?: return null
            runCatching { file.writeBytes(bytes) }
            return logo
        } finally { conn.disconnect() }
    }

    private fun decode(bytes: ByteArray): Logo? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val image = if (bounds.outWidth > 0) {
            if (bounds.outWidth == 161 && bounds.outHeight == 81) return null
            val largest = maxOf(bounds.outHeight, bounds.outWidth)
            if (largest > 8192) return null
            bounds.inJustDecodeBounds = false
            while (largest / bounds.inSampleSize.coerceAtLeast(1) > 384) {
                bounds.inSampleSize = bounds.inSampleSize.coerceAtLeast(1) * 2
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) ?: return null
        } else {
            if (bytes.size > 256000) return null
            val text = bytes.toString(Charsets.UTF_8)
            if (!text.contains("<svg") || text.contains("<!ENTITY", true) || text.contains("<image", true)) return null
            val svg = SVG.getFromString(text)
            val ratio = svg.documentAspectRatio.takeIf { it in 0.1f..12f } ?: 1f
            val w = minOf(256, (144 * ratio).toInt())
            val h = (w / ratio).toInt()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                svg.renderToCanvas(Canvas(it), RectF(0f, 0f, w.toFloat(), h.toFloat()))
            }
        }
        var light = 0
        var pixels = 0
        for (x in 0 until image.width step 4) for (y in 0 until image.height step 4) {
            val p = image.getPixel(x, y)
            if (Color.alpha(p) < 120) continue
            pixels++
            if (Color.red(p) + Color.green(p) + Color.blue(p) > 680) light++
        }
        if (pixels == 0) return null
        image.setHasMipMap(true)
        return Logo(image, light > pixels * 0.55)
    }

    fun close() {
        bundled.shutdownNow()
        io.shutdownNow()
        ui.removeCallbacksAndMessages(null)
        loading.clear()
        memory.evictAll()
    }
}

package tv.volna.live

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

enum class Signal { UNKNOWN, CHECKING, RESPONDS, VIDEO, FAILED }

object ManifestProbe {
    fun identifiesVideo(data: ByteArray, size: Int): Boolean {
        if (size <= 0) return false
        if (size > 376 && data[0] == 0x47.toByte() && data[188] == data[0] && data[376] == data[0]) return true
        val body = String(data, 0, size, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\n', '\r')
        return (body.startsWith("#EXTM3U") &&
            (body.contains("#EXT-X-STREAM-INF") || body.contains("#EXT-X-TARGETDURATION"))) ||
            body.startsWith("<MPD") || (body.startsWith("<?xml") && body.contains("<MPD")) ||
            (body.length > 8 && body.substring(4, 8) == "ftyp")
    }

    internal fun childPlaylistOrSegment(text: String): String? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (!text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) return null
        val entries = lines.filterNot { it.startsWith('#') || it.startsWith('\uFEFF') }
        if (entries.isEmpty()) return null
        if ("#EXT-X-STREAM-INF" in text) {
            val video = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF:") && "RESOLUTION=" in it }
            return if (video < 0) entries.first() else lines.drop(video + 1).firstOrNull { !it.startsWith('#') }
        }
        // The very last part may still be propagating across the broadcaster's CDN.
        return entries[(entries.size - 2).coerceAtLeast(0)]
    }

    internal fun isFragment(data: ByteArray, encrypted: Boolean = false): Boolean {
        if (data.size < 64) return false
        if (data.size > 376 && data[0] == 0x47.toByte() && data[188] == data[0] && data[376] == data[0]) return true
        val box = String(data, 4, 4, Charsets.US_ASCII)
        if (box in listOf("styp", "moof", "ftyp", "sidx", "emsg", "mdat")) return true
        if (String(data, 0, 3, Charsets.US_ASCII) == "ID3") return true
        return encrypted && data.take(64).count { it < 0 } >= 12
    }

    fun responds(source: Source): Boolean {
        val deadline = System.nanoTime() + 8000000000L
        fun sample(start: URL, fragment: Boolean): Pair<URL, ByteArray>? {
            var url = start
            repeat(4) {
                val left = (deadline - System.nanoTime()) / 1000000L
                if (left <= 0 || !Importer.usable(url.toString()) || Thread.currentThread().isInterrupted) return null
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = minOf(left, 3200L).toInt()
                conn.readTimeout = minOf(left, 3600L).toInt()
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", source.agent.ifEmpty { APP_USER_AGENT })
                if (source.referer.isNotEmpty()) conn.setRequestProperty("Referer", source.referer)
                if (fragment) conn.setRequestProperty("Range", "bytes=0-2047")
                try {
                    val status = conn.responseCode
                    if (status in listOf(301, 302, 303, 307, 308)) {
                        url = URL(url, conn.getHeaderField("Location") ?: return null)
                        return@repeat
                    }
                    if (status !in 200..299) return null
                    conn.inputStream.use { input ->
                        val buf = ByteArray(if (fragment) 2048 else 8192)
                        var n = 0
                        while (n < buf.size && System.nanoTime() < deadline) {
                            val count = input.read(buf, n, buf.size - n)
                            if (count <= 0) break
                            n += count
                            if (n >= 512 && (fragment || buf[0] == 0x47.toByte())) break
                        }
                        if (!fragment && n == buf.size) {
                            // Exclude the incomplete trailing URI of a long playlist.
                            val newline = buf.lastIndexOf(10.toByte())
                            if (newline > 0) n = newline + 1
                        }
                        return url to buf.copyOf(n)
                    }
                } finally { conn.disconnect() }
            }
            return null
        }
        var url = URL(source.url)
        repeat(3) {
            val (finalUrl, data) = sample(url, false) ?: return false
            if (!identifiesVideo(data, data.size)) return false
            val manifest = String(data, Charsets.UTF_8)
            if ("#EXTM3U" !in manifest) return true
            val next = URL(finalUrl, childPlaylistOrSegment(manifest) ?: return false)
            if ("#EXT-X-STREAM-INF" !in manifest) {
                val bytes = sample(next, true)?.second ?: return false
                return isFragment(bytes, "#EXT-X-KEY:METHOD=AES-128" in manifest)
            }
            url = next
        }
        return false
    }
}

class StreamHealth(private val change: () -> Unit) {
    private data class Result(val status: Signal, val time: Long = System.currentTimeMillis())
    private val cache = ConcurrentHashMap<String, Result>()
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val recent = mutableMapOf<String, Long>()
    private val checking = mutableSetOf<String>()
    private val notify = Runnable { change() }
    var running = false
        private set
    var completed = 0
        private set
    var total = 0
        private set
    @Volatile private var batch = 0

    fun signal(source: Source): Signal {
        val r = cache[source.url] ?: return Signal.UNKNOWN
        val ttl = if (r.status == Signal.FAILED) 120000 else 1800000
        return if (System.currentTimeMillis() - r.time in 0..ttl.toLong()) r.status else Signal.UNKNOWN
    }

    fun signal(c: Channel): Signal {
        var good = false
        var unknown = false
        for (src in c.sources) when (signal(src)) {
            Signal.VIDEO -> return Signal.VIDEO
            Signal.RESPONDS -> good = true
            Signal.UNKNOWN -> unknown = true
            else -> Unit
        }
        return when {
            good -> Signal.RESPONDS
            c.id in checking -> Signal.CHECKING
            unknown && System.currentTimeMillis() - (recent[c.id] ?: 0L) !in 0L..120000L -> Signal.UNKNOWN
            else -> Signal.FAILED
        }
    }

    fun mark(s: Source, status: Signal) {
        cache[s.url] = Result(status)
        main.removeCallbacks(notify)
        main.postDelayed(notify, 150)
    }

    fun priority(s: Source) = when (signal(s)) {
        Signal.VIDEO -> 0
        Signal.RESPONDS -> 1
        Signal.FAILED -> 3
        else -> 2
    }

    // Never open a restricted channel as a side effect of viewing a list.
    fun check(list: List<Channel>, force: Boolean = false, finish: (() -> Unit)? = null) {
        if (pool.isShutdown) return
        val targets = list.filter { !it.restricted && it.id !in checking &&
            (force || signal(it) == Signal.UNKNOWN) }.distinctBy { it.id }
        if (targets.isEmpty()) { finish?.invoke(); return }
        val ticket = batch
        if (!running) { completed = 0; total = 0 }
        total += targets.size
        running = true
        var left = targets.size
        for (c in targets) {
            checking.add(c.id)
            pool.execute {
                val candidates = c.sources.sortedBy(::priority).distinctBy { it.url.substringAfter("://").substringBefore("/") }.take(3)
                for (s in candidates) {
                    if (pool.isShutdown || ticket != batch) break
                    if (signal(s) == Signal.VIDEO && !force) break
                    val prev = cache[s.url]
                    val ok = runCatching { ManifestProbe.responds(s) }.getOrDefault(false)
                    if (ticket == batch && !(ok && prev?.status == Signal.VIDEO && signal(s) == Signal.VIDEO)) {
                        val result = Result(if (ok) Signal.RESPONDS else Signal.FAILED)
                        if (prev == null) cache.putIfAbsent(s.url, result) else cache.replace(s.url, prev, result)
                    }
                    if (ok) break
                }
                main.post {
                    if (pool.isShutdown || ticket != batch) return@post
                    recent[c.id] = System.currentTimeMillis()
                    checking.remove(c.id)
                    completed++
                    running = checking.isNotEmpty()
                    if (--left == 0) finish?.invoke()
                    if (!main.hasCallbacksCompat(notify)) main.postDelayed(notify, 350)
                }
            }
        }
        change()
    }

    private fun Handler.hasCallbacksCompat(r: Runnable): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 29) hasCallbacks(r) else false

    fun close() {
        batch++
        pool.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }
}

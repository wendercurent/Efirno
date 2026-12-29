package tv.volna.live

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

enum class Signal { UNKNOWN, CHECKING, RESPONDS, VIDEO, FAILED }

internal enum class SignalBadge {
    NONE, CHECKING, RESPONDS, VIDEO, STABLE, RELIABLE, FAILED, UNSTABLE;

    val label get() = when (this) {
        NONE -> ""
        CHECKING -> tr("Проверка…","Checking…")
        RESPONDS -> tr("Есть сигнал","Signal found")
        VIDEO -> tr("Есть видео","Video found")
        STABLE -> tr("Стабильно","Stable")
        RELIABLE -> tr("Надёжный","Reliable")
        FAILED -> tr("Нет ответа","No response")
        UNSTABLE -> tr("Нестабильно","Unstable")
    }
}

internal fun signalBadge(state: Signal, record: PlaybackRecord?, now: Long,
                         frame: Boolean, stableSource: Boolean): SignalBadge = when {
    state == Signal.FAILED -> SignalBadge.FAILED
    record?.reliable(now) == true -> SignalBadge.RELIABLE
    record?.confirmed(now) == true -> SignalBadge.STABLE
    state == Signal.VIDEO -> if (stableSource) SignalBadge.STABLE else SignalBadge.VIDEO
    record != null && record.failures > 1 && record.lastFailure > record.time &&
        now - record.lastFailure in 0..900000 -> SignalBadge.UNSTABLE
    state == Signal.RESPONDS -> SignalBadge.RESPONDS
    state == Signal.CHECKING -> SignalBadge.CHECKING
    frame -> SignalBadge.VIDEO
    else -> SignalBadge.NONE
}

internal fun channelSignal(results: List<Signal>, checking: Boolean): Signal = when {
    Signal.VIDEO in results -> Signal.VIDEO
    Signal.RESPONDS in results -> Signal.RESPONDS
    checking -> Signal.CHECKING
    Signal.UNKNOWN in results -> Signal.UNKNOWN
    else -> Signal.FAILED
}

internal fun probeCandidates(ordered: List<Source>): List<Source> {
    val unique = ordered.distinctBy { it.url }
    val hosts = unique.distinctBy { it.url.substringAfter("://").substringBefore("/").lowercase() }
    return (hosts + unique).distinctBy { it.url }.take(3)
}

internal fun autoCheckNotice() = tr(
    "В безлимитной сети Эфирно проверяет видимые каналы по HTTPS, пока вы листаете каталог. Серверы получают короткие запросы и видят ваш IP. Личный плейлист исключён.",
    "On unmetered networks, Efirno checks visible channels over HTTPS while you browse. Providers receive short requests and see your IP. Personal playlists are excluded.")

internal fun visibleChannels(items: List<Channel>, first: Int, last: Int): List<Channel> {
    if (first !in items.indices || last < first) return emptyList()
    return items.subList(first, minOf(items.lastIndex,last) + 1)
}

internal fun manualCheckTargets(candidates: List<Channel>, visible: List<Channel>): List<Channel> {
    // Start where the user is looking. Fill the remainder from different hosts.
    val near = visible.mapTo(hashSetOf()) { it.id }
    val (onScreen, other) = candidates.partition { it.id in near }
    val seen = hashSetOf<String>()
    val (distinct, rest) = other.partition { c ->
        seen.add(c.sources.first().url.substringAfter("://").substringBefore('/'))
    }
    return (onScreen + distinct + rest).take(36)
}

internal fun automaticChecks(channels: List<Channel>, enabled: Boolean, unmetered: Boolean,
                             limit: Int = 12, needsCheck: (Channel) -> Boolean = { true }): List<Channel> {
    if (!enabled || !unmetered) return emptyList()
    return channels.asSequence().mapNotNull { c ->
        if (c.restricted || c.id.startsWith(PERSONAL)) return@mapNotNull null
        val secure = c.sources.filter { it.url.startsWith("https://") }
        when (secure.size) {
            0 -> null
            c.sources.size -> c
            else -> c.copy(sources = secure)
        }
    }.filter(needsCheck).take(limit).toList()
}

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

    internal fun childPlaylistOrSegment(text: String) = children(text).firstOrNull()

    private val videoCodec = Regex("avc[13]|hevc|hev1|hvc1|vp0?9|av01|dvhe",RegexOption.IGNORE_CASE)

    internal fun children(text: String): List<String> {
        val body = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (!body.startsWith("#EXTM3U")) return emptyList()
        val lines = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if ("#EXT-X-STREAM-INF" in body) {
            var info: String? = null
            val variants = mutableListOf<Pair<String,Boolean>>()
            for (line in lines) {
                if (line.startsWith("#EXT-X-STREAM-INF:")) info = line
                if (line.startsWith('#')) continue
                val tags = info ?: continue
                variants.add(line to ("RESOLUTION=" in tags || videoCodec.containsMatchIn(tags)))
                info = null
            }
            val video = variants.filter { it.second }.ifEmpty { variants }
            return video.map { it.first }.distinct().take(2)
        }
        // Prefer a complete segment behind the live edge. Another may still
        // be available when one CDN object has expired.
        val entries = lines.filterNot { it.startsWith('#') }
        return listOfNotNull(entries.getOrNull(entries.size-2),entries.lastOrNull()).distinct()
    }

    internal fun isFragment(data: ByteArray, encrypted: Boolean = false): Boolean {
        if (data.size < 64) return false
        if (data.size > 376 && data[0] == 0x47.toByte() && data[188] == data[0] && data[376] == data[0]) return true
        val box = String(data, 4, 4, Charsets.US_ASCII)
        if (box in listOf("styp", "moof", "ftyp", "sidx", "emsg", "mdat")) return true
        if (String(data, 0, 3, Charsets.US_ASCII) == "ID3") return true
        return encrypted && data.take(64).count { it < 0 } >= 12
    }

    fun responds(source: Source, secureOnly: Boolean = false): Boolean {
        val deadline = System.nanoTime() + 8000000000L
        fun sample(start: URL, fragment: Boolean): Pair<URL, ByteArray>? {
            var url = start
            var range = fragment
            repeat(4) {
                val left = (deadline - System.nanoTime()) / 1000000L
                if (secureOnly && url.protocol != "https") return null
                if (left <= 0 || !Importer.usable(url.toString()) || Thread.currentThread().isInterrupted) return null
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = minOf(left, 3200L).toInt()
                conn.readTimeout = minOf(left, 3600L).toInt()
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", source.agent.ifEmpty { APP_USER_AGENT })
                if (source.referer.isNotEmpty()) conn.setRequestProperty("Referer", source.referer)
                if (range) conn.setRequestProperty("Range", "bytes=0-2047")
                try {
                    val status = conn.responseCode
                    if (status in listOf(301, 302, 303, 307, 308)) {
                        url = URL(url, conn.getHeaderField("Location") ?: return null)
                        return@repeat
                    }
                    if (range && status in listOf(400,416)) {
                        range = false
                        return@repeat
                    }
                    if (status !in 200..299) return null
                    conn.inputStream.use { input ->
                        val buf = ByteArray(if (fragment) 2048 else 32768)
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
        fun probe(url: URL, depth: Int): Boolean {
            val (finalUrl, data) = sample(url, false) ?: return false
            if (!identifiesVideo(data, data.size)) return false
            val manifest = String(data, Charsets.UTF_8)
            if ("#EXTM3U" !in manifest) return true
            val master = "#EXT-X-STREAM-INF" in manifest
            if (master && depth >= 2) return false
            return children(manifest).any { child ->
                try {
                    val next = URL(finalUrl,child)
                    if (master) probe(next,depth+1)
                    else sample(next,true)?.second?.let {
                        isFragment(it,"#EXT-X-KEY:METHOD=AES-128" in manifest)
                    } == true
                } catch (_: java.io.IOException) { false }
            }
        }
        return probe(URL(source.url),0)
    }
}

class StreamHealth(private val change: () -> Unit) {
    private data class Result(val status: Signal, val time: Long = System.currentTimeMillis())
    private val cache = ConcurrentHashMap<String, Result>()
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val checking = mutableSetOf<String>()
    private var notificationPending = false
    private val notify = Runnable { notificationPending = false; change() }

    private fun queueChange(delay: Long) {
        if (notificationPending) return
        notificationPending = true
        main.postDelayed(notify,delay)
    }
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

    fun checking(c: Channel) = c.id in checking

    fun signal(c: Channel): Signal = if (c.sources.size == 1) {
        val result = signal(c.sources.first())
        if (result != Signal.VIDEO && result != Signal.RESPONDS && checking(c)) Signal.CHECKING else result
    } else channelSignal(c.sources.map(::signal),checking(c))

    // Probe at most one alternative while the player is still starting. Never probe the
    // URL that is already being opened by the decoder, or queue old channel switches.
    private val backup = Executors.newSingleThreadExecutor()
    @Volatile private var switchId = 0
    fun cancelBackup() { switchId++ }
    fun checkBackup(c: Channel, source: Source, ready: () -> Unit) {
        if (c.restricted || backup.isShutdown || checking(c)) return
        val ticket = ++switchId
        val previous = cache[source.url]
        backup.execute {
            if (ticket != switchId || backup.isShutdown) return@execute
            val ok = runCatching { ManifestProbe.responds(source) }.getOrDefault(false)
            if (ticket == switchId && ok) main.post {
                if (ticket != switchId || backup.isShutdown) return@post
                val result = Result(Signal.RESPONDS)
                if (previous == null) cache.putIfAbsent(source.url,result)
                else if (signal(source) != Signal.VIDEO) cache.replace(source.url,previous,result)
                ready()
            }
        }
    }

    fun mark(s: Source, status: Signal) {
        cache[s.url] = Result(status)
        queueChange(150)
    }

    fun priority(s: Source) = when (signal(s)) {
        Signal.VIDEO -> 0
        Signal.RESPONDS -> 1
        Signal.FAILED -> 3
        else -> 2
    }

    // Never open a restricted channel as a side effect of viewing a list.
    fun check(list: List<Channel>, force: Boolean = false, secureOnly: Boolean = false, finish: (() -> Unit)? = null) {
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
                val candidates = probeCandidates(c.sources.sortedBy(::priority))
                for (s in candidates) {
                    if (pool.isShutdown || ticket != batch) break
                    if (signal(s) == Signal.VIDEO && !force) break
                    val prev = cache[s.url]
                    val ok = runCatching { ManifestProbe.responds(s,secureOnly) }.getOrDefault(false)
                    if (ticket == batch && signal(s) != Signal.VIDEO) {
                        val result = Result(when {
                            !ok -> Signal.FAILED
                            signal(s) == Signal.VIDEO -> Signal.VIDEO
                            else -> Signal.RESPONDS
                        })
                        if (prev == null) cache.putIfAbsent(s.url, result) else cache.replace(s.url, prev, result)
                    }
                    if (ok) break
                }
                main.post {
                    if (pool.isShutdown || ticket != batch) return@post
                    checking.remove(c.id)
                    completed++
                    running = checking.isNotEmpty()
                    if (--left == 0) finish?.invoke()
                    queueChange(350)
                }
            }
        }
        change()
    }

    fun stopChecks() {
        batch++
        checking.clear()
        total = 0
        completed = 0
        running = false
        main.removeCallbacks(notify)
        notificationPending = false
    }

    fun close() {
        stopChecks()
        cancelBackup()
        backup.shutdownNow()
        pool.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }
}

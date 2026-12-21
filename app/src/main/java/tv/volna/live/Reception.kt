package tv.volna.live

import android.annotation.TargetApi
import android.content.Context
import android.net.http.HttpEngine
import android.os.Build
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpEngineDataSource
import java.util.concurrent.Executors

internal enum class BufferMode(val min: Int, val max: Int, val start: Int, val resume: Int, val offset: Long) {
    FAST(6000,15000,600,1200,0),
    AUTO(12000,30000,1000,2200,0),
    SAFE(20000,45000,2400,5000,15000);
    val label get() = when (this) {
        FAST -> tr("Быстрый","Fast")
        AUTO -> tr("Сбалансированный","Balanced")
        SAFE -> tr("Стабильный","Stable")
    }
}

internal fun retryableStatus(code: Int) = code == 0 || code == 408 || code == 429 || code in 500..599

@UnstableApi
internal fun streamFactory(context: Context, src: Source, modern: Boolean, safe: Boolean): HttpDataSource.Factory {
    val agent = src.agent.ifEmpty { APP_USER_AGENT }
    val timeout = if (safe) 10000 else 6500
    val advanced = if (modern && Build.VERSION.SDK_INT >= 34 && src.url.startsWith("https://"))
        runCatching { ModernHttp.factory(context,agent,timeout) }.getOrNull() else null
    val http: HttpDataSource.Factory = advanced ?: DefaultHttpDataSource.Factory().setUserAgent(agent)
        .setConnectTimeoutMs(4500).setReadTimeoutMs(timeout).setAllowCrossProtocolRedirects(true)
    if (src.referer.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to src.referer))
    return http
}

@TargetApi(34)
@UnstableApi
private object ModernHttp {
    private val callbacks = Executors.newFixedThreadPool(2)
    private var engine: HttpEngine? = null
    fun factory(context: Context, agent: String, timeout: Int): HttpDataSource.Factory {
        val client = engine ?: HttpEngine.Builder(context.applicationContext)
            .setEnableHttp2(true).setEnableQuic(true).build().also { engine = it }
        return HttpEngineDataSource.Factory(client,callbacks).setUserAgent(agent)
            .setConnectionTimeoutMs(4500).setReadTimeoutMs(timeout)
    }
}

internal class Reception(private val context: Context) {
    private val cache = mutableMapOf<String,PlaybackRecord>()
    private var network = "other"
    private var recordsLoaded = false
    fun updateNetwork() {
        val type = runCatching {
            val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
            val cap = cm.getNetworkCapabilities(cm.activeNetwork)
            when {
                cap?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)==true -> "wifi"
                cap?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)==true -> "mobile"
                cap?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)==true -> "lan"
                else -> "other"
            }
        }.getOrDefault("other")
        if (type != network) { cache.clear(); recordsLoaded=false; network=type }
    }
    fun networkLabel() = when(network) {
        "wifi" -> "Wi-Fi"
        "mobile" -> tr("Мобильная сеть","Mobile")
        "lan" -> "Ethernet"
        else -> tr("Текущая сеть","Current network")
    }
    fun record(c: Channel): PlaybackRecord? {
        if (c.restricted) return null
        if (!recordsLoaded) {
            val prefix = "device.$network."
            for ((key,value) in prefs.all) {
                if (key.startsWith(prefix) && value is String)
                    cache[key.removePrefix(prefix)] = PlaybackRecord.decode(value)
            }
            recordsLoaded = true
        }
        return cache[c.id]
    }
    fun confirmed(c: Channel, now: Long) = record(c)?.confirmed(now)==true
    fun save(c: Channel, success: Boolean, delay: Long, height: Int) {
        if (c.restricted) return
        val now = System.currentTimeMillis()
        val r = record(c) ?: PlaybackRecord()
        val next = if (success) r.started(now,delay,height) else r.failed(now)
        cache[c.id]=next
        prefs.edit().putString("device.$network.${c.id}",next.encode()).apply()
    }
    fun tested(c: Channel, delay:Long, height:Int) {
        if (c.restricted) return
        prefs.edit().putString("test.$network.${c.id}",PlaybackRecord(System.currentTimeMillis(),delay,height).encode()).apply()
    }
    fun frame(c: Channel): PlaybackRecord? = if (c.restricted) null else
        prefs.getString("test.$network.${c.id}",null)?.let(PlaybackRecord::decode)
    fun reset() {
        cache.clear()
        prefs.edit().clear().apply()
    }

    private val prefs = context.getSharedPreferences("reception",0)
    private fun Source.id() = network + url.hashCode().toString()
    private fun fresh(stamp: Long, ttl: Long) = stamp > 0 && System.currentTimeMillis() - stamp in 0..ttl
    fun priority(s: Source): Int {
        val id = s.id()
        if (fresh(prefs.getLong("bad$id",0),900000L)) return 4
        if (!fresh(prefs.getLong("ok$id",0),7L*86400000)) return 2
        return if (prefs.getLong("ms$id",0) < 5000) 0 else 1
    }
    fun stable(s: Source, startup: Long) {
        val id = s.id()
        prefs.edit().remove("bad$id").putLong("ok$id",System.currentTimeMillis())
            .putLong("ms$id",startup).apply()
    }
    fun stall(s: Source) {
        val id = s.id()
        prefs.edit().putLong("bad$id",System.currentTimeMillis())
            .putInt("drops$id",prefs.getInt("drops$id",0)+1).apply()
    }
    fun summary(s: Source): String {
        val id = s.id()
        val ms = prefs.getLong("ms$id",0)
        val count = prefs.getInt("drops$id",0)
        return listOfNotNull(if (ms > 0) tr("Последний стабильный запуск ","Last stable startup ") + ms + tr(" мс"," ms") else null,
            if (count > 0) tr("Сбоев · ","Stalls · ") + count else null).joinToString("   ")
    }
    fun confirm(c: Channel) {
        if (!c.restricted) prefs.edit().putLong("cc."+c.id,System.currentTimeMillis()).apply()
    }
    fun captions(c: Channel) = !c.restricted && fresh(prefs.getLong("cc."+c.id,0L),30L*86400000)
}

internal class Journey(context: Context) {
    private val prefs = context.getSharedPreferences("journey",0)
    val countries get() = prefs.getStringSet("visited",emptySet()).orEmpty().toSet()
    val favorites get() = prefs.getStringSet("stars",emptySet()).orEmpty().toSet()
    val count get() = prefs.getStringSet("channels",emptySet()).orEmpty().size
    val history get() = prefs.getString("history","").orEmpty().split(',').filter { it.isNotBlank() }
    var unseen: Boolean
        get() = prefs.getBoolean("unseen",false)
        set(value) { prefs.edit().putBoolean("unseen",value).apply() }
    fun watch(c: Channel) {
        if (c.restricted) return
        val ids = prefs.getStringSet("channels",emptySet()).orEmpty()
        prefs.edit().putStringSet("channels",ids + c.id).putStringSet("visited",countries + c.country)
            .putString("history",orderedIds(history,c.country,0).take(30).joinToString(",")).apply()
    }
    fun toggle(code: String) {
        prefs.edit().putStringSet("stars",if (code in favorites) favorites - code else favorites + code).apply()
    }
    fun clear() { prefs.edit().clear().apply() }
}

// Prefer a different source on startup. A running stream or a single source
// gets one reconnect, including when a full startup timeout has elapsed.
internal fun reconnect(transient: Boolean, recovered: Boolean, rendered: Boolean, onlyChoice: Boolean) =
    transient && !recovered && (rendered || onlyChoice)

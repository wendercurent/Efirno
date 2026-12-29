package tv.volna.live

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal const val APP_USER_AGENT = "Efirno/${BuildConfig.VERSION_NAME} Android"

class Repository(private val context: Context) {
    private val saved = File(context.filesDir, "catalog-v6.gz")
    private val prefs = context.getSharedPreferences("catalog", 0)

    fun load(): List<Channel> = local() + personal.channels()

    internal val personal = PersonalFiles(context)
    val version get() = prefs.getLong("version",0L)
    val lastCheck get() = prefs.getLong("checked",0L)

    private fun local(): List<Channel> {
        if (saved.isFile) {
            val rows = try { CatalogFile.read(saved.inputStream()) }
            catch (_: Exception) { saved.delete(); null }
            if (rows != null) return withBundledFeeds(rows)
        }
        return CatalogFile.read(context.assets.open("catalog.bin"))
    }

    // Older signed catalogues predate FAST. Keep the verified file byte-for-byte
    // intact, and defer to the publisher once it carries its own FAST registry.
    private fun withBundledFeeds(rows: List<Channel>): List<Channel> {
        if (FastChannels.included(rows)) return rows
        return context.assets.open("fast.tsv").bufferedReader().useLines {
            Importer.order(FastChannels.merge(rows, it))
        }
    }

    fun due(): Boolean {
        val now = System.currentTimeMillis()
        return now - lastCheck !in 0L until 21600000L && now - prefs.getLong("attempt",0) !in 0L until 900000L
    }

    private fun signedRefresh(): List<Channel>? {
        val base = "https://github.com/wendercurent/Efirno-Catalog/releases"
        val index = File.createTempFile("catalog", ".idx",context.cacheDir)
        val part = File(context.filesDir,"verified.part")
        try {
            download("$base/latest/download/catalog.idx",index,2048)
            val lines = index.readLines()
            require(lines.size == 2)
            val key = java.security.KeyFactory.getInstance("RSA").generatePublic(
                java.security.spec.X509EncodedKeySpec(context.assets.open("catalog.pub").use { it.readBytes() }))
            val snapshot = signedIndex(lines[0],android.util.Base64.decode(lines[1],0),key,maxOf(1797802594L,version))
            val unchanged = if (saved.isFile) {
                saved.length() == snapshot.size.toLong() && snapshot.matches(saved.readBytes())
            } else {
                context.assets.open("catalog.bin").use { snapshot.matches(it.readBytes()) }
            }
            if (unchanged) {
                prefs.edit().putLong("version",snapshot.version).putLong("checked",System.currentTimeMillis()).apply()
                return null
            }
            download("$base/download/r${snapshot.version}/catalog.bin",part,snapshot.size)
            check(snapshot.matches(part.readBytes()))
            val rows = CatalogFile.read(part.inputStream())
            require(rows.size >= 2000 && rows.all { c -> c.sources.isNotEmpty() && c.sources.all { Importer.usable(it.url) } })
            check(part.renameTo(saved))
            prefs.edit().putLong("version",snapshot.version).putLong("checked",System.currentTimeMillis()).commit()
            return withBundledFeeds(rows) + personal.channels()
        } finally { part.delete(); index.delete() }
    }

    private fun download(url: String, dest: File, cap: Int = 32 * 1024 * 1024) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 18000
        connection.setRequestProperty("User-Agent", APP_USER_AGENT)
        try {
            check(connection.responseCode == 200 && connection.url.protocol == "https")
            connection.inputStream.use { input ->
                dest.outputStream().buffered().use { out ->
                    val bytes = ByteArray(16384)
                    var size = 0
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        size += n
                        require(size <= cap)
                        out.write(bytes, 0, n)
                    }
                    require(size > 0)
                }
            }
        } finally { connection.disconnect() }
    }

    // A verified, identical snapshot needs no reparse or UI update.
    fun refresh(direct: Boolean = false): List<Channel>? = synchronized(Repository::class.java) {
        prefs.edit().putLong("attempt", System.currentTimeMillis()).apply()
        if (!direct) return@synchronized signedRefresh()
        val tmp = File(context.cacheDir, "update").apply { mkdirs() }
        val fresh = File(context.filesDir, "catalog.part")
        try {
            for (file in listOf("blocklist", "streams", "channels", "feeds")) {
                download("https://iptv-org.github.io/api/" + file + ".json", File(tmp, file + ".json"))
            }
            val extra = File(tmp, "free.m3u")
            val logos = File(tmp, "logos.json")
            try {
                download("https://iptv-org.github.io/api/logos.json", logos)
            } catch (_: Exception) { logos.delete() }
            try {
                download("https://cdn.jsdelivr.net/gh/Free-TV/IPTV@master/playlist.m3u8", extra)
            } catch (_: Exception) { extra.delete() }
            for ((file, url) in listOf(
                "kodi.m3u" to "https://raw.githubusercontent.com/jnk22/kodinerds-iptv/master/iptv/kodi/kodi_tv.m3u",
                "nexonic.m3u" to "https://nexonic-technologies.github.io/nexonic-iptv/playlists/all.m3u",
                "index.m3u" to "https://iptv-org.github.io/iptv/index.m3u",
                "public.m3u" to "https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u"
            ) + Importer.international.toList()) {
                val dest = File(tmp,file)
                try { download(url,dest) } catch (_: Exception) { dest.delete() }
            }
            val subdivisions = mutableMapOf<String, String>()
            val cities = mutableMapOf<String, String>()
            context.assets.open("geo.tsv").bufferedReader().useLines { lines ->
                lines.forEach {
                    val code = it.substringBefore('\t')
                    val map = if ('-' in code) subdivisions else cities
                    map[code] = it.substringAfter('\t')
                }
            }
            val editions = context.assets.open("editions.tsv").bufferedReader().use { it.readLines() }
            var channels = context.assets.open("fast.tsv").bufferedReader().useLines {
                Importer.compile(tmp, subdivisions, cities, editions, it)
            }
            if (!logos.isFile) {
                val old = load().associate { it.id to it.logos }
                channels = channels.map {
                    if (it.restricted) it else it.copy(logos = (old[it.id].orEmpty() + it.logos).distinct().take(4))
                }
            }
            require(channels.size > 2000 && channels.any { it.country == "RU" })
            CatalogFile.write(channels, fresh)
            check(fresh.renameTo(saved))
            File(context.filesDir, "catalog-v5.gz").delete()
            prefs.edit().putLong("checked",0L).apply()
            channels + personal.channels()
        } finally {
            fresh.delete()
            tmp.listFiles()?.forEach { it.delete() }
        }
    }
}

object Pin {
    fun valid(value: String) = value.length in 4..8 && value.all { it in '0'..'9' }
    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 80000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    fun create(pin: String): ByteArray {
        require(valid(pin))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return salt + hash(pin, salt)
    }
    fun verify(pin: String, saved: ByteArray): Boolean =
        valid(pin) && saved.size == 48 &&
            MessageDigest.isEqual(saved.copyOfRange(16, 48), hash(pin, saved.copyOfRange(0, 16)))
}

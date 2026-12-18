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
    private val saved = File(context.filesDir, "catalog-v5.gz")
    private val prefs = context.getSharedPreferences("catalog", 0)

    fun load(): List<Channel> {
        if (saved.isFile) {
            try { return CatalogFile.read(saved.inputStream()) }
            catch (_: Exception) { saved.delete() }
        }
        return CatalogFile.read(context.assets.open("catalog.bin"))
    }

    fun due(): Boolean {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        val last = if (saved.isFile) saved.lastModified() else installed
        val now = System.currentTimeMillis()
        return now - last > 2 * 86400000L && now - prefs.getLong("attempt", 0) > 3600000L
    }

    private fun download(url: String, dest: File) {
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
                        require(size <= 32 * 1024 * 1024)
                        out.write(bytes, 0, n)
                    }
                    require(size > 0)
                }
            }
        } finally { connection.disconnect() }
    }

    fun refresh(): List<Channel> = synchronized(Repository::class.java) {
        prefs.edit().putLong("attempt", System.currentTimeMillis()).apply()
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
            )) {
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
            var channels = Importer.compile(tmp, subdivisions, cities)
            if (!logos.isFile) {
                val old = load().associate { it.id to it.logos }
                channels = channels.map {
                    if (it.restricted) it else it.copy(logos = (old[it.id].orEmpty() + it.logos).distinct().take(4))
                }
            }
            require(channels.size > 2000 && channels.any { it.country == "RU" })
            CatalogFile.write(channels, fresh)
            check(fresh.renameTo(saved))
            channels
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

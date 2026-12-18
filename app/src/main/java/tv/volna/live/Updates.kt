package tv.volna.live

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import com.google.gson.JsonParser
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class Release(val tag: String, val url: String, val sha: String)

class UpdateProvider : FileProvider()

internal object Updates {
    const val HOME = "https://github.com/wendercurent/Efirno"
    private const val FEED = "https://api.github.com/repos/wendercurent/Efirno/releases?per_page=30"
    private val pattern = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})(?:-(alpha|beta|rc)[.-]?(\d{1,6}))?""")

    private fun version(tag: String): List<Int>? {
        val parts = pattern.matchEntire(tag)?.groupValues ?: return null
        return parts.subList(1,4).map { it.toInt() } +
            listOf(listOf("alpha","beta","rc","").indexOf(parts[4]), parts[5].toIntOrNull() ?: 0)
    }

    fun newer(tag: String, installed: String): Boolean {
        val candidate = version(tag) ?: return false
        val current = version(installed) ?: return false
        val first = current.indices.firstOrNull { candidate[it] != current[it] } ?: return false
        return candidate[first] > current[first]
    }

    private fun validatedRelease(tag: String, sha: String): Release? {
        if (version(tag) == null || !sha.matches(Regex("[0-9a-f]{64}"))) return null
        return Release(tag,"$HOME/releases/download/$tag/Efirno.apk",sha)
    }

    fun cached(prefs: SharedPreferences): Release? {
        val tag = prefs.getString("update.tag",null) ?: return null
        val sha = prefs.getString("update.sha",null) ?: return null
        return validatedRelease(tag,sha)?.takeIf { newer(tag,BuildConfig.VERSION_NAME) }
    }

    fun latest(json: String): Release {
        var best: Release? = null
        for (item in JsonParser.parseString(json).asJsonArray) {
            val obj = item.asJsonObject
            val tag = obj.str("tag_name")
            if (obj.str("draft") != "false" || version(tag) == null) continue
            val url = "$HOME/releases/download/$tag/Efirno.apk"
            val asset = obj.getAsJsonArray("assets")?.firstOrNull {
                it.asJsonObject.str("browser_download_url") == url
            }?.asJsonObject ?: continue
            val sha = asset.str("digest").removePrefix("sha256:")
            val entry = validatedRelease(tag,sha) ?: continue
            if (best == null || newer(tag,best.tag)) best = entry
        }
        return checkNotNull(best)
    }

    private fun fetch(url: String, output: OutputStream, limit: Int, report: ((TransferStatus) -> Unit)? = null) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 18000
        conn.setRequestProperty("User-Agent", APP_USER_AGENT)
        try {
            val code = conn.responseCode
            if (code != 200) throw DownloadIssue("GitHub · HTTP $code")
            if (conn.url.protocol != "https") throw DownloadIssue(tr("Требуется HTTPS","HTTPS required"))
            conn.inputStream.buffered().use { input ->
                val buffer = ByteArray(32768)
                var total = 0
                val meter = ByteMeter("APK",conn.contentLength.toLong(),report)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= limit && !Thread.currentThread().isInterrupted)
                    output.write(buffer,0,count)
                    meter.update(total)
                }
            }
        } finally { conn.disconnect() }
    }

    fun checkLatest(): Release {
        val data = java.io.ByteArrayOutputStream()
        fetch(FEED,data,2 * 1024 * 1024)
        return latest(data.toString("UTF-8"))
    }

    fun apk(context: Context, release: Release) = File(context.cacheDir,"updates/" + release.sha + ".apk")

    fun clean(context: Context, keep: Release?) {
        val current = keep?.let { apk(context,it) }
        File(context.cacheDir,"updates").listFiles()?.filter { it != current && it.isFile }?.forEach { it.delete() }
    }

    // Only offer an in-place upgrade of this exact app, signed by the same key.
    @Suppress("DEPRECATION")
    private fun verifyPackage(context: Context, file: File, release: Release) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName,flags)
        val candidate = pm.getPackageArchiveInfo(file.absolutePath,flags)
            ?: throw DownloadIssue(tr("Android не распознал APK","Android could not read this APK"))
        val newerCode = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode > installed.longVersionCode
            else candidate.versionCode > installed.versionCode
        if (candidate.packageName != context.packageName)
            throw DownloadIssue(tr("APK предназначен для другого приложения","APK belongs to a different app"))
        if (!newerCode || candidate.versionName != release.tag.removePrefix("v"))
            throw DownloadIssue(tr("APK не соответствует версии обновления","APK does not match the update version"))
        fun signers(info: android.content.pm.PackageInfo) =
            (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)?.toSet().orEmpty()
        val expected = signers(installed)
        if (expected.isEmpty() || expected != signers(candidate))
            throw DownloadIssue(tr("Подпись APK отличается. Обновление остановлено.","APK signer mismatch. Update stopped."))
    }

    fun prepare(context: Context, release: Release, report: (TransferStatus) -> Unit): Intent {
        require(release == validatedRelease(release.tag,release.sha) && newer(release.tag,BuildConfig.VERSION_NAME))
        val file = apk(context,release)
        val directory = checkNotNull(file.parentFile)
        if (!directory.isDirectory && !directory.mkdirs()) throw WriteIssue(java.io.IOException("mkdir"))
        clean(context,release)
        val temporary = File(directory,"incoming.apk")
        try {
            val existing = file.isFile
            if (!existing) temporary.outputStream().buffered().use { fetch(release.url,it,100 * 1024 * 1024,report) }
            val candidate = if (existing) file else temporary
            report(TransferStatus(tr("Проверка SHA-256 и подписи","Checking SHA-256 and signature")))
            val digest = MessageDigest.getInstance("SHA-256")
            candidate.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer,0,read)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha)
                throw DownloadIssue(tr("Контрольная сумма APK не совпала. Повторите загрузку.","APK checksum mismatch. Download again."))
            verifyPackage(context,candidate,release)
            if (!existing && !candidate.renameTo(file)) throw WriteIssue(java.io.IOException("rename"))
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally { temporary.delete() }
        val uri = FileProvider.getUriForFile(context,context.packageName + ".updates",file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_RETURN_RESULT,true)
    }

    fun canInstall(context: Context) = Build.VERSION.SDK_INT < 26 ||
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
}

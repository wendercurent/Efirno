package tv.volna.live

import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import com.google.gson.JsonParser
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class Release(val tag: String, val url: String, val sha: String)

internal object Updates {
    const val HOME = "https://github.com/wendercurent/Efirno"
    private const val FEED = "https://api.github.com/repos/wendercurent/Efirno/releases/latest"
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

    private val stable = Regex("""v[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}""")
    private val shaPattern = Regex("sha256:[0-9a-f]{64}")
    private fun validatedRelease(tag: String, sha: String): Release? {
        if (!stable.matches(tag) || !shaPattern.matches("sha256:$sha")) return null
        return Release(tag,"$HOME/releases/download/$tag/Efirno.apk",sha)
    }

    // Test builds can inspect the published version but cannot install it as an update.
    fun available(tag: String, sha: String, installed: String = BuildConfig.VERSION_NAME): Release? =
        validatedRelease(tag,sha)?.takeIf { newer(tag,installed.removeSuffix("-test")) }

    // Only the label is cached. Downloading requires matching fresh, public release metadata.
    fun cached(prefs: SharedPreferences): Release? {
        val tag = prefs.getString("update.tag",null) ?: return null
        val sha = prefs.getString("update.sha",null) ?: return null
        return available(tag,sha)
    }

    fun latest(json: String): Release {
        val parsed = JsonParser.parseString(json)
        val rows = if (parsed.isJsonArray) parsed.asJsonArray.toList() else listOf(parsed)
        var best: Release? = null
        for (item in rows) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val tag = obj.str("tag_name")
            if (!stable.matches(tag) || listOf("draft","prerelease").any {
                    val flag = obj.get(it)
                    flag == null || !flag.isJsonPrimitive || !flag.asJsonPrimitive.isBoolean || flag.asBoolean
                }) continue
            val url = "$HOME/releases/download/$tag/Efirno.apk"
            val asset = obj.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray?.singleOrNull {
                it.isJsonObject && it.asJsonObject.str("name") == "Efirno.apk"
            }?.asJsonObject ?: continue
            if (asset.str("browser_download_url") != url || asset.str("state") != "uploaded") continue
            val digest = asset.str("digest")
            if (!shaPattern.matches(digest)) continue
            val entry = validatedRelease(tag,digest.removePrefix("sha256:")) ?: continue
            if (best == null || newer(tag,best.tag)) best = entry
        }
        return checkNotNull(best)
    }

    private fun fetch(url: String, output: OutputStream, limit: Int, report: ((TransferStatus) -> Unit)? = null) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-cache")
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

    fun clean(context: Context) {
        File(context.cacheDir,"updates").listFiles()?.filter { it.isFile }?.forEach { it.delete() }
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

    fun fileName(release: Release) = "Efirno-${release.tag}.apk"

    private fun confirmPublished(release: Release) {
        if (checkLatest() != release) throw DownloadIssue(tr(
            "Выпуск отозван или изменён. Проверьте обновления ещё раз.",
            "The release changed or was withdrawn. Check for updates again."))
    }

    // Never start an installer or reuse a downloaded APK. The destination becomes
    // visible only after verification. Pre-29 devices use the user's document picker.
    fun save(context: Context, release: Release, destination: Uri?, report: (TransferStatus) -> Unit) {
        require(release == validatedRelease(release.tag,release.sha) && newer(release.tag,BuildConfig.VERSION_NAME))
        require(destination == null || destination.scheme == "content")
        confirmPublished(release)
        val folder = File(context.cacheDir,"updates")
        if (!folder.isDirectory && !folder.mkdirs()) throw WriteIssue(java.io.IOException("mkdir"))
        val tmp = File.createTempFile("verified-", ".apk", folder)
        try {
            tmp.outputStream().buffered().use { fetch(release.url,it,100 * 1024 * 1024,report) }
            report(TransferStatus(tr("Проверка SHA-256 и подписи","Checking SHA-256 and signature")))
            val digest = MessageDigest.getInstance("SHA-256")
            tmp.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer,0,n)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha)
                throw DownloadIssue(tr("Контрольная сумма APK не совпала.","APK checksum mismatch."))
            verifyPackage(context,tmp,release)
            confirmPublished(release)
            check(!Thread.currentThread().isInterrupted)
            if (destination != null) {
                context.contentResolver.openOutputStream(destination,"w")?.buffered()?.use { out ->
                    tmp.inputStream().use { it.copyTo(out) }
                } ?: throw java.io.IOException("Destination unavailable")
            } else if (Build.VERSION.SDK_INT >= 29) saveToDownloads(context,release,tmp)
            else throw java.io.IOException("Missing destination")
        } finally { tmp.delete() }
    }

    @android.annotation.TargetApi(29)
    private fun saveToDownloads(context: Context, release: Release, file: File) {
        val store = context.contentResolver
        val target = store.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,fileName(release))
            put(MediaStore.MediaColumns.MIME_TYPE,"application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }) ?: throw java.io.IOException("Downloads unavailable")
        try {
            val stream = store.openOutputStream(target,"w") ?: throw java.io.IOException("Cannot write update")
            stream.buffered().use { out -> file.inputStream().use { it.copyTo(out) } }
            check(store.update(target,ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING,0)
            },null,null) == 1)
        } catch (e: Exception) {
            runCatching { store.delete(target,null,null) }
            throw e
        }
    }
}

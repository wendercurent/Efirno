package tv.volna.live

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.*
import android.net.Uri
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

internal data class SpeechModel(val id: String, val lang: String, val bytes: Long, val expanded: Long, val sha: String) {
    val heavy get() = !id.startsWith("vosk-model-small-")
    // The older Russian lgraph acoustic model is narrowband and rejects 16 kHz PCM.
    val sampleRate get() = if (id == "vosk-model-ru-0.10-lgraph") 8000 else 16000
    val mb get() = (bytes + 999999) / 1000000
    val space get() = (bytes + expanded) / 1000000 + 40
    val label get() = languageName(lang) + " · " + when {
        sampleRate == 8000 -> tr("Расширенная · 8 кГц","Extended · 8 kHz")
        heavy -> tr("Расширенная", "Extended")
        else -> tr("Лёгкая", "Light")
    }
    val url get() = "https://alphacephei.com/vosk/models/$id.zip"

    fun advice(ram: Long, cores: Int, low: Boolean) = when {
        low || ram < 1450 -> tr("Мало памяти, возможны паузы", "Low memory, stalls possible")
        heavy && (ram < 3500 || cores < 4) -> tr("Лучше лёгкая версия", "Try Light first")
        cores < 4 || ram < 2000 -> tr("Проверьте на эфире", "Test during playback")
        else -> tr("Подходит по характеристикам", "Likely compatible")
    }
}

internal fun languageName(code: String): String = java.util.Locale.forLanguageTag(code)
    .getDisplayLanguage(Lang.locale).replaceFirstChar { it.titlecase(Lang.locale) }

/** The digest pins the data archive. No code, executable plug-in or native library is downloaded. */
internal fun unpackModel(zip: File, stage: File, spec: SpeechModel, checkActive: () -> Unit) {
    verifyArchive(zip,spec,checkActive)
    extractArchive(zip,stage,spec,checkActive) {}
}

internal fun verifyArchive(zip: File, spec: SpeechModel, checkActive: () -> Unit) {
    require(zip.length() == spec.bytes)
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(65536)
    zip.inputStream().use { input ->
        while (true) {
            checkActive()
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf,0,n)
        }
    }
    require(digest.digest().joinToString("") { "%02x".format(it) }.equals(spec.sha,true))
}

private fun extractArchive(zip: File, stage: File, spec: SpeechModel, checkActive: () -> Unit, progress: (Long) -> Unit) {
    if (!stage.mkdir()) throw WriteIssue(IOException("mkdir"))
    val buf = ByteArray(65536)
    val prefix = stage.canonicalPath + File.separator
    var total = 0L
    ZipInputStream(zip.inputStream().buffered()).use { input ->
        while (true) {
            val entry = input.nextEntry ?: break
            checkActive()
            require(entry.name.startsWith(spec.id + "/"))
            if (entry.isDirectory) continue
            val file = File(stage,entry.name.substringAfter('/'))
            require(file.canonicalPath.startsWith(prefix) && !file.exists())
            file.parentFile!!.mkdirs()
            file.outputStream().use { out ->
                while (true) {
                    checkActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= spec.expanded)
                    out.write(buf,0,n)
                    progress(total)
                }
            }
        }
    }
    require(total == spec.expanded && File(stage,"am/final.mdl").length() > 0)
}

/** Process-wide, so downloads survive rotating the phone or leaving settings. */
internal class SpeechModels private constructor(context: Context) {
    companion object {
        @Volatile private var instance: SpeechModels? = null
        fun get(context: Context): SpeechModels = instance ?: synchronized(this) {
            instance ?: SpeechModels(context.applicationContext).also { instance = it }
        }
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val root = File(context.noBackupFilesDir,"speech").apply { mkdirs() }
    val list = context.assets.open("speech.tsv").bufferedReader().readLines().map {
        val (id,lang,bytes,expanded,sha) = it.split('\t')
        SpeechModel(id,lang,bytes.toLong(),expanded.toLong(),sha)
    }
    private val manager = context.getSystemService(ActivityManager::class.java)
    fun memory() = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
    val low get() = manager.isLowRamDevice
    val ram = memory().totalMem / 1000000
    val cores = Runtime.getRuntime().availableProcessors()
    val free get() = root.usableSpace / 1000000
    fun file(m: SpeechModel) = File(root,m.id)
    fun installed(m: SpeechModel) = file(m).isDirectory
    fun find(id: String?) = list.firstOrNull { it.id == id && installed(it) }
    var changed: (() -> Unit)? = null
    var busy: SpeechModel? = null
        private set
    private val resolver = context.contentResolver
    var progressChanged: (() -> Unit)? = null
    var progress = TransferStatus("")
        private set
    var failed: SpeechModel? = null
        private set
    var error = ""
        private set
    @Volatile private var cancelled = false
    private val leases = mutableSetOf<String>()
    @Synchronized fun acquire(m: SpeechModel) = installed(m) && leases.add(m.id)
    @Synchronized fun release(m: SpeechModel) { leases.remove(m.id) }

    init {
        worker.execute {
            File(root,"incoming.zip").delete()
            File(root,"unpacked").deleteRecursively()
            File(root,"removed").deleteRecursively()
        }
    }

    @Synchronized fun delete(m: SpeechModel): Boolean {
        if (m.id in leases || busy != null) return false
        val removed = File(root,"removed")
        if (!file(m).renameTo(removed)) return false
        worker.execute { removed.deleteRecursively() }
        error = ""
        return true
    }

    private var transfer: ModelTransfer? = null
    fun cancel() {
        cancelled = true
        progress = TransferStatus(tr("Отмена…","Cancelling…"))
        progressChanged?.invoke()
        transfer?.let { job -> Thread { runCatching { job.interrupt() } }.start() }
    }
    private fun checkActive() { if (cancelled) throw InterruptedIOException() }

    fun install(m: SpeechModel, source: Uri? = null) {
        if (busy != null || installed(m)) return
        if (free < m.space) {
            failed = m
            error = tr("Для установки требуется ", "Installation requires ") + m.space + " MB"
            changed?.invoke()
            return
        }
        error = ""
        failed = null
        busy = m
        cancelled = false
        val job = ModelTransfer()
        transfer = job
        val copying = tr("Чтение ZIP","Reading ZIP")
        progress = TransferStatus(if (source == null) tr("Подключаемся…","Connecting…") else copying)
        changed?.invoke()
        worker.execute {
            val zip = File(root,"incoming.zip")
            val stage = File(root,"unpacked")
            fun report(value: TransferStatus) {
                main.post {
                    if (transfer === job && !cancelled) {
                        progress = value
                        progressChanged?.invoke()
                    }
                }
            }
            fun meter(title: String, size: Long): (Long) -> Unit {
                var last = -1L
                return { bytes ->
                    val percent = bytes * 100 / size
                    if (last != percent) {
                        last = percent
                        report(TransferStatus.bytes(title,bytes,size))
                    }
                }
            }
            val result = runCatching {
                checkActive()
                if (zip.exists() && !zip.delete()) throw WriteIssue(IOException("zip"))
                if (source == null) job.download(m,zip,::checkActive,::report)
                else {
                    val input = resolver.openInputStream(source)
                        ?: throw FileNotFoundException()
                    input.use { copyArchive(it,zip,0,m.bytes,::checkActive,meter(copying,m.bytes)) }
                    report(TransferStatus(tr("Проверка SHA-256","Checking SHA-256")))
                    verifyArchive(zip,m,::checkActive)
                }
                checkActive()
                try {
                    extractArchive(zip,stage,m,::checkActive,meter(tr("Распаковка","Extracting"),m.expanded))
                    checkActive()
                    if (!stage.renameTo(file(m))) throw IOException("rename")
                } catch (e: IOException) { throw WriteIssue(e) }
            }
            zip.delete()
            stage.deleteRecursively()
            main.post {
                busy = null
                transfer = null
                progress = TransferStatus("")
                if (result.isFailure && !cancelled) {
                    failed = m
                    val e = result.exceptionOrNull()!!
                    error = when {
                        source == null -> transferReason(e) + tr("\nМожно выбрать ZIP из «Загрузок».","\nYou can also select a ZIP from Downloads.")
                        e is WriteIssue -> transferReason(e)
                        e is IllegalArgumentException || e is DownloadIssue ->
                            tr("Нужен оригинальный архив ","Select the original archive ") + m.id + ".zip"
                        else -> tr("Не удалось прочитать ZIP. Сохраните файл на устройство.","Cannot read ZIP. Save it on the device first.")
                    }
                }
                changed?.invoke()
            }
        }
    }
}

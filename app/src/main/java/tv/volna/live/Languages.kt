package tv.volna.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.*
import java.util.concurrent.Executors
import com.google.android.gms.tasks.Tasks

/** The English pivot is part of the engine. A model download always requires an explicit user action. */
internal class Languages private constructor() {
    companion object {
        val shared by lazy { Languages() }
        val codes = listOf("en","ru","ko","de","fr","es","ja","it","tr","uk","pt","pl","ar","zh","hi")
    }
    private val manager = runCatching { RemoteModelManager.getInstance() }.getOrNull()
    @Volatile var installed = setOf("en")
        private set
    var busy = ""
        private set
    var error = ""
        private set
    var changed: (() -> Unit)? = null
    var progressChanged: (() -> Unit)? = null
    var progress = TransferStatus("")
        private set
    var failedCode = ""
        private set
    var ready: (() -> Unit)? = null
    private var revision = 0
    init { refresh() }
    fun refresh() {
        val current = ++revision
        val task = runCatching { manager?.getDownloadedModels(TranslateRemoteModel::class.java) }.getOrNull()
        if (task == null) {
            error = tr("Модуль перевода недоступен","Translation module unavailable")
            return
        }
        task.addOnSuccessListener { models ->
            if (current != revision) return@addOnSuccessListener
            val previous = installed
            installed = models.map { it.language }.toSet() + "en"
            if (previous != installed && changed == null) ready?.invoke()
            changed?.invoke()
        }.addOnFailureListener {
            if (current != revision) return@addOnFailureListener
            error = tr("Не удалось прочитать список языков","Could not check installed languages")
            changed?.invoke()
        }
    }
    fun manage(context: Context, code: String, remove: Boolean) {
        if (busy.isNotBlank() || code !in codes || code == "en") return
        revision++
        busy = code
        error = ""
        failedCode = ""
        progress = TransferStatus(if (remove) tr("Удаление…","Removing…") else tr("Запрашиваем пакет…","Requesting pack…"))
        changed?.invoke()
        val monitor = if (remove) null else PackProgress(context) { progress = it; progressChanged?.invoke() }
        fun complete(failure: Exception?) {
            monitor?.stop()
            busy = ""
            if (failure != null) {
                failedCode = code
                val reason = (failure as? MlKitException)?.errorCode
                error = when (reason) {
                    MlKitException.NETWORK_ISSUE -> tr("Пакет недоступен по сети","Cannot reach translation service")
                    MlKitException.NOT_ENOUGH_SPACE -> tr("Недостаточно места для пакета","Not enough space for the pack")
                    MlKitException.MODEL_HASH_MISMATCH -> tr("Пакет повреждён. Повторите загрузку.","Pack verification failed. Try again.")
                    else -> tr("Не удалось обработать пакет","Could not process pack") + " · ML Kit " +
                        (reason?.toString() ?: failure.javaClass.simpleName)
                }
            } else {
                installed = if (remove) installed - code else installed + code
                if (changed == null) ready?.invoke()
            }
            changed?.invoke()
            refresh()
        }
        try {
            val model = TranslateRemoteModel.Builder(code).build()
            val service = checkNotNull(manager)
            val task = if (remove) service.deleteDownloadedModel(model)
                else service.download(model,DownloadConditions.Builder().build())
            monitor?.start()
            task.addOnCompleteListener {
                complete(if (it.isSuccessful) null else it.exception ?: IllegalStateException())
            }
        } catch (e: Exception) { complete(e) }
    }
    fun supports(from: String,to: String) = from in installed && to in installed && from != to
    fun translator(from: String,to: String) = runCatching {
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
    }.getOrNull()
}

internal fun listingLanguage(country: String) = when(country) {
    "KR" -> "ko"
    "RU","BY","KZ","KG" -> "ru"
    "UA" -> "uk"
    "DE","AT" -> "de"
    "FR" -> "fr"
    "ES","MX","AR","CL","CO" -> "es"
    "BR","PT" -> "pt"
    "TR" -> "tr"
    "JP" -> "ja"
    "IT" -> "it"
    "PL" -> "pl"
    "CN","TW" -> "zh"
    "AE","SA","EG" -> "ar"
    else -> "en"
}

/** Translate current programmes first. Keep text local, keyed by language pair and original title. */
internal class GuideTranslation(context: Context, private val update: () -> Unit) {
    private val prefs = context.getSharedPreferences("volna",0)
    private val cache = context.getSharedPreferences("translatedListings",0)
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    @Volatile var inBackground = false
    var issue = ""
        private set
    fun source(country: String) = prefs.getString("guide.from.$country","").orEmpty().ifEmpty { listingLanguage(country) }
    val target get() = prefs.getString("guide.to","").orEmpty()
    fun apply(schedule: Schedule, country: String, ids: Set<String>) {
        val token = ++generation
        issue = ""
        val to = target
        val from = source(country)
        val rows = schedule.shows.flatMap { (id,shows) ->
            shows.forEach { it.translation = ""; it.translatedDescription = "" }
            if (id in ids) shows else emptyList()
        }
        if (rows.isEmpty() || to.isEmpty() || from == to) return
        val languages = Languages.shared
        if (!languages.supports(from,to)) {
            issue = tr("Установите пакеты перевода","Install translation packs") + " · " +
                listOf(from,to).filterNot { it in languages.installed }.joinToString { languageName(it) }
            return
        }
        val now = System.currentTimeMillis()
        pool.execute {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            if (token != generation) return@execute
            val translator = languages.translator(from,to) ?: run {
                main.post { if (token == generation) {
                    issue = tr("Модуль перевода недоступен","Translation module unavailable")
                    update()
                } }
                return@execute
            }
            var dirty = false
            var last = 0L
            val pending = mutableMapOf<String,String>()
            var count = cache.all.size
            fun flush() {
                if (pending.isEmpty()) return
                val edit = cache.edit()
                if (count + pending.size > 2000) { edit.clear(); count = 0 }
                for ((key,value) in pending) edit.putString(key,value)
                edit.apply()
                count += pending.size
                pending.clear()
            }
            fun translate(original: String): String {
                if (original.isBlank()) return ""
                val key = "$from>$to $original"
                val found = pending[key] ?: cache.getString(key,null)
                if (found != null) return found
                val result = Tasks.await(translator.translate(original),20,java.util.concurrent.TimeUnit.SECONDS)
                // Leave CPU time for playback and live captions during long schedule imports.
                Thread.sleep(16)
                pending[key] = result
                if (pending.size >= 80) flush()
                return result
            }
            try {
                val ordered = rows.filter { it.end > now }.sortedBy { it.start.coerceAtLeast(now) }
                for (description in listOf(false,true)) {
                    for (show in ordered) {
                        while (inBackground && token == generation) Thread.sleep(1000)
                        if (token != generation || Thread.interrupted()) return@execute
                        val original = if (description) show.description else show.title
                        if (original.isBlank()) continue
                        val value = translate(original)
                        if (token != generation) return@execute
                        if (description) show.translatedDescription = value else show.translation = value
                        dirty = true
                        if (System.currentTimeMillis() - last > 2000) {
                            main.post { if (token == generation) update() }
                            last = System.currentTimeMillis()
                            dirty = false
                        }
                    }
                }
            } catch (_: Exception) {
                main.post { if (token == generation) {
                    issue = tr("Перевод недоступен. Проверьте пакеты языков.","Translation unavailable. Check language packs.")
                    update()
                } }
            } finally {
                flush()
                translator.close()
                if (dirty) main.post { if (token == generation) update() }
            }
        }
    }
    fun close() { generation++; pool.shutdownNow(); main.removeCallbacksAndMessages(null) }
}

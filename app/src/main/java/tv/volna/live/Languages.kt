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
        val codes = listOf("en","ru","ko","de","fr","es","ja","it","tr","uk","pt","pl","ar","zh","hi",
            "nl","cs","sv","bg","he","fi","hu","ro","el","no","da","sk","sl","lt","lv","et","be","hr","th","vi","id","ms","ka","fa","sq","ca","is","ur")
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
    "ES","MX","AR","CL","CO","BO","CR","DO","EC","HN","PA","PE","PR","PY","SV","UY","VE" -> "es"
    "BR","PT" -> "pt"
    "TR" -> "tr"
    "JP" -> "ja"
    "IT" -> "it"
    "PL" -> "pl"
    "CN","TW" -> "zh"
    "AE","SA","EG","MA","QA","PS" -> "ar"
    "CZ" -> "cs"
    "NL" -> "nl"
    "IL" -> "he"
    "DK" -> "da"
    "SE" -> "sv"
    "NO" -> "no"
    "FI" -> "fi"
    "GR","CY" -> "el"
    "BG" -> "bg"
    "RO","MD" -> "ro"
    "HU" -> "hu"
    "HR" -> "hr"
    "SK" -> "sk"
    "SI" -> "sl"
    "TH" -> "th"
    "VN" -> "vi"
    "ID" -> "id"
    "MY" -> "ms"
    "LT" -> "lt"
    "LV" -> "lv"
    "EE" -> "et"
    "GE" -> "ka"
    "AL" -> "sq"
    "IS" -> "is"
    else -> "en"
}

internal fun guideLanguage(tag: String, country: String, override: String, text: String = ""): String {
    if (override.isNotBlank()) return override
    captionLanguage(tag).takeIf { it.isNotEmpty() }?.let { return it }
    if (text.isNotBlank()) {
        if (text.none { it.isLetter() }) return ""
        if (text.any { it in '가'..'힣' }) return "ko"
        if (text.any { it in 'ぁ'..'ヿ' }) return "ja"
        if (text.any { it in 'А'..'я' || it == 'ё' }) return when {
            text.any { it in "іїєґІЇЄҐ" } -> "uk"
            country == "BG" -> "bg"
            country == "UA" -> "uk"
            else -> "ru"
        }
    }
    return listingLanguage(country)
}

internal data class GuideReport(val total: Int, val current: Int, val descriptions: Int,
    val foreign: Int, val missing: Set<String>, val unsupported: Int, val available: Int)

/** Count channels, not programmes. Do not mix in other cached countries or restricted listings. */
internal fun guideReport(channels: List<Channel>, schedule: Schedule, country: String, now: Long,
                        override: String, target: String, installed: Set<String>): GuideReport {
    var total = 0
    var current = 0
    var descriptions = 0
    var foreign = 0
    var unsupported = 0
    var available = 0
    val missing = linkedSetOf<String>()
    for (c in channels) {
        if (c.country != country || c.restricted) continue
        total++
        val shows = schedule.shows[c.id] ?: continue
        if (shows.any { it.end > now && it.start < now + 86400000L }) available++
        val live = schedule.current(c.id,now) ?: continue
        current++
        if (live.description.isNotBlank()) descriptions++
        if (target.isBlank()) continue
        var needsTranslation = false
        var unknown = false
        fun check(text: String, tag: String) {
            if (text.isBlank()) return
            val code = guideLanguage(tag,country,override,text)
            if (code.isBlank() || code == target) return
            if (code !in Languages.codes) { unknown = true; return }
            needsTranslation = true
            if (target !in installed) missing.add(target)
            if (code !in installed) missing.add(code)
        }
        check(live.original,live.language)
        check(live.description,live.descriptionLanguage)
        if (needsTranslation) foreign++
        if (unknown) unsupported++
    }
    return GuideReport(total,current,descriptions,foreign,missing,unsupported,available)
}

/** Inactive countries and unselected descriptions must not compete with video and live captions. */
internal fun wantsTranslation(show: Show, description: Boolean, local: Boolean, focused: Boolean,
                              now: Long, selectedTime: Long): Boolean {
    if (show.end <= now) return false
    if (focused) return true
    if (!local || description) return false
    return show.onAir(if (selectedTime > now) selectedTime else now)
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
    val target get() = prefs.getString("guide.to",if (Lang.english) "" else "ru").orEmpty()
    private var lastSettings = ""
    fun apply(schedule: Schedule, country: String, countries: Map<String,String>, focus: String?, selectedTime: Long = 0L) {
        val token = ++generation
        issue = ""
        val to = target
        val languages = Languages.shared
        val installed = languages.installed
        val overrides = countries.values.toSet().associateWith { prefs.getString("guide.from.$it","").orEmpty() }
        val settings = "$to|$overrides|$installed"
        if (settings != lastSettings) {
            lastSettings = settings
            schedule.shows.values.forEach { rows -> rows.forEach { it.translation = ""; it.translatedDescription = "" } }
        }
        if (schedule.shows.isEmpty() || to.isEmpty()) return
        val now = System.currentTimeMillis()
        pool.execute {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            if (token != generation) return@execute
            data class Work(val show: Show, val language: String, val desc: Boolean, val priority: Int)
            val work = mutableListOf<Work>()
            for ((id,list) in schedule.shows) {
                val region = countries[id] ?: continue
                val focused = id == focus
                if (region != country && !focused) continue
                val manual = overrides[region].orEmpty()
                if (token != generation) return@execute
                for (show in list) {
                    if (show.end <= now) continue
                    val live = show.onAir(now)
                    fun add(desc: Boolean, text: String, lang: String) {
                        if (text.isBlank() || !wantsTranslation(show,desc,region==country,focused,now,selectedTime)) return
                        val from = guideLanguage(lang,region,manual,text)
                        if (from.isEmpty() || from == to || from !in Languages.codes) return
                        if (from !in installed || to !in installed) return
                        val phase = when {
                            focused && (live || show.onAir(selectedTime)) -> 0
                            focused && show.start - now < 7200000 -> 1
                            focused && !desc -> 2
                            !desc -> 3
                            else -> 4
                        }
                        work.add(Work(show,from,desc,phase))
                    }
                    if (show.translation.isBlank()) add(false,show.original,show.language)
                    if (show.translatedDescription.isBlank()) add(true,show.description,show.descriptionLanguage)
                }
            }
            if (work.isEmpty() || token != generation) return@execute
            var translator: Translator? = null
            var activeLanguage = ""
            var dirty = false
            var last = 0L
            val pending = mutableMapOf<String,String>()
            // One disk update per completed request, no churn from partially translated schedules.
            fun flush() {
                if (pending.isEmpty()) return
                val edit = cache.edit()
                if (cache.all.size + pending.size > 2000) edit.clear()
                for ((key,value) in pending) edit.putString(key,value)
                edit.apply()
                pending.clear()
            }
            fun translate(original: String, from: String): String {
                if (original.isBlank()) return ""
                val key = "$from>$to $original"
                val found = pending[key] ?: cache.getString(key,null)
                if (found != null) return found
                if (activeLanguage != from) {
                    translator?.close()
                    translator = languages.translator(from,to)
                    activeLanguage = from
                }
                val result = Tasks.await(checkNotNull(translator).translate(original),20,java.util.concurrent.TimeUnit.SECONDS)
                // Leave CPU time for playback and live captions during long schedule imports.
                Thread.sleep(16)
                pending[key] = result

                return result
            }
            try {
                val failed = hashSetOf<String>()
                work.sortWith(compareBy<Work> { it.priority }.thenBy { it.language }.thenBy { it.show.start })
                for ((show,from,desc) in work) {
                    while (inBackground && token == generation) Thread.sleep(1000)
                    if (token != generation || Thread.interrupted()) return@execute
                    if (from in failed) continue
                    val value = try { translate(if (desc) show.description else show.original,from) }
                        catch (_: Exception) { failed.add(from); continue }
                    if (token != generation) return@execute
                    if (desc) show.translatedDescription = value else show.translation = value
                    dirty = true
                    if (System.currentTimeMillis() - last > 1500) {
                        main.post { if (token == generation) update() }
                        last = System.currentTimeMillis()
                        dirty = false
                    }
                }
                if (failed.isNotEmpty()) main.post { if (token == generation) {
                    issue = tr("Не удалось перевести","Translation failed") + " · " + failed.joinToString { languageName(it) }
                    update()
                } }
            } catch (_: Exception) {
                main.post { if (token == generation) {
                    issue = tr("Перевод недоступен. Проверьте пакеты языков.","Translation unavailable. Check language packs.")
                    update()
                } }
            } finally {
                if (token == generation) flush()
                translator?.close()
                if (dirty) main.post { if (token == generation) update() }
            }
        }
    }
    fun close() { generation++; pool.shutdownNow(); main.removeCallbacksAndMessages(null) }
}

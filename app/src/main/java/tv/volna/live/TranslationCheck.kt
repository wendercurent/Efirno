package tv.volna.live

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper

/** A real translation request using the same installed packs as the player. */
internal object TranslationCheck {
    private val sample = mapOf(
        "en" to "Good evening. Welcome to the news.", "ru" to "Добрый вечер. Смотрите выпуск новостей.",
        "ko" to "안녕하세요. 오늘의 뉴스입니다.", "de" to "Guten Abend. Willkommen zu den Nachrichten.",
        "fr" to "Bonsoir. Voici les nouvelles.", "es" to "Buenas noches. Estas son las noticias.",
        "ja" to "こんばんは。今日のニュースです。", "it" to "Buonasera. Ecco le notizie.",
        "tr" to "İyi akşamlar. İşte haberler.", "uk" to "Добрий вечір. До вашої уваги новини.",
        "pt" to "Boa noite. Aqui estão as notícias.", "pl" to "Dobry wieczór. Czas na wiadomości.",
        "ar" to "مساء الخير. إليكم الأخبار.", "zh" to "晚上好。欢迎收看新闻。", "hi" to "नमस्कार। आज की खबरें।",
        "nl" to "Goedenavond. Hier is het nieuws.", "cs" to "Dobrý večer. Zde jsou zprávy.",
        "sv" to "God kväll. Här är nyheterna.", "bg" to "Добър вечер. Ето новините.",
        "he" to "ערב טוב. הנה החדשות.", "fi" to "Hyvää iltaa. Tässä uutiset.",
        "hu" to "Jó estét. Íme a hírek.", "ro" to "Bună seara. Iată știrile.",
        "el" to "Καλησπέρα. Ακολουθούν οι ειδήσεις.", "no" to "God kveld. Her er nyhetene.",
        "da" to "God aften. Her er nyhederne.", "sk" to "Dobrý večer. Tu sú správy.",
        "sl" to "Dober večer. Tu so novice.", "lt" to "Labas vakaras. Štai naujienos.",
        "lv" to "Labvakar. Šeit ir ziņas.", "et" to "Tere õhtust. Siin on uudised.",
        "be" to "Добры вечар. Сённяшнія навіны.", "hr" to "Dobra večer. Slijede vijesti.",
        "th" to "สวัสดีตอนเย็น นี่คือข่าววันนี้", "vi" to "Chào buổi tối. Đây là bản tin.",
        "id" to "Selamat malam. Ini berita hari ini.", "ms" to "Selamat malam. Ini berita hari ini.",
        "ka" to "საღამო მშვიდობისა. ეს არის ახალი ამბები.", "fa" to "عصر بخیر. این هم اخبار.",
        "sq" to "Mirëmbrëma. Ja lajmet.", "ca" to "Bona nit. Aquí teniu les notícies.",
        "is" to "Gott kvöld. Hér eru fréttirnar.", "ur" to "شام بخیر۔ یہ ہیں آج کی خبریں۔"
    )

    fun show(a: Activity, from: String, to: String) {
        val packs = Languages.shared
        val missing = listOf(from,to).filterNot { it in packs.installed }
        val builder = AlertDialog.Builder(a).setTitle(languageName(from) + " → " + languageName(to))
            .setNegativeButton(tr("Закрыть","Close"),null)
        if (missing.isNotEmpty()) {
            val code = missing.first()
            if (packs.busy.isNotEmpty()) {
                builder.setMessage(tr("Дождитесь завершения загрузки и повторите проверку.","Wait until the pack is ready, then test again.") +
                    "\n\n" + languageName(packs.busy)).show()
                return
            }
            builder.setMessage(tr("Нужно скачать пакеты Google Translate. Около 30 МБ на язык.",
                "Google Translate packs are needed. About 30 MB per language.") +
                "\n\n" + missing.joinToString { languageName(it) })
            builder.setPositiveButton(tr("Скачать · ","Download · ")+languageName(code)) { _,_ ->
                packs.manage(a.applicationContext,code,false)
            }
            builder.show()
            return
        }
        val original = sample[from] ?: return
        val fail = tr("Перевод недоступен. Проверьте языковые пакеты.","Translation unavailable. Check your language packs.")
        val model = packs.translator(from,to) ?: run { builder.setMessage(fail).show(); return }
        val window = builder.setMessage(original + "\n\n" + tr("Переводим…","Translating…")).show()
        val handler = Handler(Looper.getMainLooper())
        var complete = false
        fun finish(result: String) {
            if (complete) return
            complete = true
            handler.removeCallbacksAndMessages(null)
            model.close()
            if (window.isShowing) window.setMessage(original + "\n\n" + result)
        }
        window.setOnDismissListener { finish("") }
        handler.postDelayed({ finish(fail) },20000)
        model.translate(original).addOnCompleteListener { task ->
            if (task.isSuccessful) finish(task.result + "\n\nGoogle Translate\n" +
                tr("Перевод текста работает. Для эфира нужен текст канала или распознавание речи.",
                    "Text translation works. Live captions need channel text or speech recognition."))
            else finish(fail)
        }
    }
}

package tv.volna.live

import java.io.*
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

internal data class TransferStatus(val text: String, val percent: Int? = null) {
    companion object {
        fun bytes(label: String, received: Long, size: Long): TransferStatus {
            if (received < 0) return TransferStatus(label)
            fun mb(n: Long) = String.format(Locale.ROOT, "%.1f", n / 1e6)
            val unit = tr("МБ","MB")
            if (size <= 0) return TransferStatus("$label · " + mb(received) + " $unit")
            val percent = (received.coerceAtMost(size) * 100 / size).toInt()
            return TransferStatus("$label · $percent% · " + mb(received) + " / " + mb(size) + " $unit",percent)
        }
    }
}

/** Limit UI work to percentage changes, or one update per 128 KiB without a known size. */
internal class ByteMeter(private val label: String, private val size: Long, private val report: ((TransferStatus) -> Unit)?) {
    private var last = -1L
    fun update(bytes: Int) {
        if (report == null) return
        val value = if (size > 0) bytes * 100L / size else bytes / 131072L
        if (value == last) return
        last = value
        report(TransferStatus.bytes(label,bytes.toLong(),size))
    }
}

internal data class Mirror(val label: String, val address: String)

// Only mirrors with the same archive fingerprint as the publisher are listed.
// SHA-256 is always checked locally, also after resuming from another host.
internal fun SpeechModel.mirrors() = buildList {
    add(Mirror("Vosk",url))
    if (!heavy && lang in setOf("ru","en","de","fr","es"))
        add(Mirror("GitHub","https://github.com/BartekReterski/VoskModels/releases/download/v1/$id.zip"))
    if (!heavy)
        add(Mirror("Hugging Face","https://huggingface.co/localstack/vosk-models/resolve/main/$id.zip"))
    if (id == "vosk-model-en-us-0.22-lgraph")
        add(Mirror("Hugging Face","https://huggingface.co/rhasspy/vosk-models/resolve/main/en/$id.zip"))
}

internal class DownloadIssue(val reason: String) : IOException(reason)
internal class WriteIssue(cause: IOException) : IOException(cause)

internal fun transferReason(failure: Throwable): String = when {
    generateSequence(failure) { it.cause }.any { it.message?.contains("ENOSPC") == true } ->
        tr("Нет места во внутренней памяти","Internal storage is full")
    failure is WriteIssue -> tr("Не удалось записать файл в память приложения","Cannot write to app storage")
    failure is DownloadIssue -> failure.reason
    failure is UnknownHostException -> tr("Не найден адрес сервера (DNS)","Server address not found (DNS)")
    failure is SSLException -> tr("Ошибка защищённого соединения (TLS). Проверьте дату устройства","TLS error. Check the device clock")
    failure is SocketTimeoutException -> tr("Сервер не ответил вовремя","Server timed out")
    failure is EOFException -> tr("Загрузка прервалась","Transfer interrupted")
    failure is IllegalArgumentException -> tr("Архив не прошёл проверку","Archive verification failed")
    failure is SecurityException -> tr("Нет доступа к файлу или сети","No access to file or network")
    else -> tr("Ошибка подключения","Connection error") + " (" + failure.javaClass.simpleName + ")"
}

private inline fun <T> storage(block: () -> T) = try { block() } catch (e: IOException) { throw WriteIssue(e) }

internal fun copyArchive(input: InputStream, zip: File, offset: Long, limit: Long,
                         active: () -> Unit, progress: (Long) -> Unit) {
    var count = offset
    val buffer = ByteArray(65536)
    val out = storage { FileOutputStream(zip,offset > 0) }
    try {
        while (true) {
            active()
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            if (count > limit) throw DownloadIssue(tr("Размер архива превышен","Archive exceeds expected size"))
            storage { out.write(buffer,0,n) }
            progress(count)
        }
    } finally { storage { out.close() } }
}

internal fun responseOffset(status: Int, range: String?, start: Long, size: Long): Long {
    if (status == 200) return 0L // This server ignored Range. Never append a full response.
    if (status != 206) throw DownloadIssue("HTTP $status")
    val parts = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(range.orEmpty().trim())?.groupValues
    if (parts == null || parts[1].toLongOrNull() != start || (parts[2].toLongOrNull() ?: -1L) !in start until size ||
        parts[3].toLongOrNull() != size) throw DownloadIssue(tr("Сервер прислал неверный фрагмент","Invalid byte range"))
    return start
}

internal class ModelTransfer(
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection }
) {
    @Volatile private var connection: HttpURLConnection? = null
    fun interrupt() { connection?.disconnect() }

    fun download(model: SpeechModel, zip: File, active: () -> Unit, report: (TransferStatus) -> Unit) {
        val sources = model.mirrors()
        val errors = linkedMapOf<String,String>()
        // Include one final retry, particularly for single-host models and dropped last segments.
        for ((i,source) in (sources + sources.first()).withIndex()) {
            active()
            val label = source.label
            val start = zip.length()
            val phase = when {
                start > 0 -> tr("Докачка","Resuming")
                i == 0 -> tr("Подключаемся","Connecting")
                i == sources.size -> tr("Повторная попытка","Retrying")
                else -> tr("Запасной сервер","Backup server")
            }
            report(TransferStatus("$phase · $label"))
            try {
                val conn = open(source.address)
                connection = conn
                try {
                    active()
                    conn.connectTimeout = 10000
                    conn.readTimeout = 20000
                    conn.useCaches = false
                    conn.setRequestProperty("Accept-Encoding","identity")
                    conn.setRequestProperty("User-Agent",APP_USER_AGENT)
                    if (start > 0) conn.setRequestProperty("Range","bytes=$start-")
                    val code = conn.responseCode
                    if (conn.url.protocol != "https") throw DownloadIssue(tr("Требуется HTTPS","HTTPS required"))
                    val offset = responseOffset(code,conn.getHeaderField("Content-Range"),start,model.bytes)
                    var last = -1L
                    conn.inputStream.buffered().use { input ->
                        copyArchive(input,zip,offset,model.bytes,active) { bytes ->
                            val percent = bytes * 100 / model.bytes
                            if (last != percent) {
                                report(TransferStatus.bytes(label,bytes,model.bytes))
                                last = percent
                            }
                        }
                    }
                } finally {
                    connection = null
                    conn.disconnect()
                }
                if (zip.length() != model.bytes) throw EOFException()
                report(TransferStatus(tr("Проверка SHA-256","Checking SHA-256")))
                try { verifyArchive(zip,model,active) }
                catch (_: IllegalArgumentException) { throw DownloadIssue(tr("Не совпадает SHA-256","SHA-256 mismatch")) }
                return
            } catch (e: IOException) {
                active()
                if (e is WriteIssue) throw e
                errors[label] = transferReason(e)
                if (zip.length() >= model.bytes || e is DownloadIssue) storage { zip.outputStream().close() }
            }
        }
        throw DownloadIssue(errors.entries.joinToString("\n") { it.key + " · " + it.value })
    }
}

package tv.volna.live

import android.app.DownloadManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** ML Kit reports completion, but no byte counts. Only use a single new transfer
 * from this app's DownloadManager queue. Never guess a total from the pack size. */
internal class PackProgress(context: Context, private val report: (TransferStatus) -> Unit) {
    private val downloads = context.applicationContext.getSystemService(DownloadManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val started = System.currentTimeMillis()
    private val since = SystemClock.elapsedRealtime()
    private var transferId: Long? = null
    private var finishing = false

    fun start() {
        worker.scheduleWithFixedDelay({
            val elapsed = (SystemClock.elapsedRealtime() - since) / 1000
            val status = runCatching { readStatus() }.getOrNull()
                ?: TransferStatus(if (finishing) tr("Установка","Installing")
                    else tr("Запрос пакета · Android не сообщает объём","Requesting pack · Android reports no size"))
            val result = if (status.percent != null) status else
                TransferStatus(status.text + " · $elapsed " + tr("с","s"))
            main.post { if (!worker.isShutdown) report(result) }
        },400,600,TimeUnit.MILLISECONDS)
    }

    fun stop() { worker.shutdownNow() }

    private fun readStatus(): TransferStatus? {
        val query = DownloadManager.Query()
        transferId?.let { query.setFilterById(it) }
        downloads.query(query)?.use { cursor ->
            fun number(column: String) = cursor.getLong(cursor.getColumnIndexOrThrow(column))
            var match: Pair<Long,TransferStatus>? = null
            var finished = false
            while (cursor.moveToNext()) {
                if (transferId == null && number(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP) < started) continue
                val id = number(DownloadManager.COLUMN_ID)
                if (match != null) return null
                val state = number(DownloadManager.COLUMN_STATUS).toInt()
                val status = when (state) {
                    DownloadManager.STATUS_PENDING -> TransferStatus(tr("В очереди на скачивание","Queued for download"))
                    DownloadManager.STATUS_RUNNING -> TransferStatus.bytes(tr("Загрузка","Downloading"),
                        number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    DownloadManager.STATUS_PAUSED -> TransferStatus(when (number(DownloadManager.COLUMN_REASON).toInt()) {
                        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> tr("Ожидаем Wi-Fi","Waiting for Wi-Fi")
                        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> tr("Ожидаем сеть","Waiting for network")
                        else -> tr("Ожидаем повтора","Waiting to retry")
                    })
                    DownloadManager.STATUS_SUCCESSFUL -> TransferStatus(tr("Установка","Installing"))
                    else -> continue
                }
                finished = state == DownloadManager.STATUS_SUCCESSFUL
                match = id to status
            }
            match?.let { (id,status) ->
                transferId = id
                finishing = status.percent == 100 || finished
                return status
            }
        }
        return null
    }
}

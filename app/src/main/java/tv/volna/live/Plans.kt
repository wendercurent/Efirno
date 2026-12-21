package tv.volna.live

import android.app.ActivityManager
import android.content.Context

internal enum class Power { LIGHT, BALANCED, FULL }
internal fun powerPlan(mode: String, mb: Long, cores: Int, low: Boolean) = when (mode) {
    "light" -> Power.LIGHT
    "full" -> Power.FULL
    "balanced" -> Power.BALANCED
    else -> when {
        low || mb <= 2450 || cores <= 2 -> Power.LIGHT
        mb >= 5500 && cores >= 6 -> Power.FULL
        else -> Power.BALANCED
    }
}

internal object Performance {
    var mb = 0L
    val cores get() = Runtime.getRuntime().availableProcessors()
    private var low = false
    var style = "standard"
    var mode = Power.BALANCED
    var pressure = false
    val light get() = pressure || mode == Power.LIGHT
    fun recommendation() = powerPlan("auto",mb,cores,low)
    fun configure(c: Context) {
        val am=c.getSystemService(ActivityManager::class.java)
        val info=ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        mb=info.totalMem/1048576
        low=am.isLowRamDevice
        pressure=info.lowMemory
        val prefs=c.getSharedPreferences("volna",0)
        style=prefs.getString("style","standard").orEmpty()
        mode=powerPlan(prefs.getString("power","auto").orEmpty(),mb,cores,low)
    }
}

internal data class Slot(val show: Show, val from: Long, val until: Long)
internal fun slots(shows: List<Show>, start: Long, end: Long) = shows.mapNotNull {
    val from=maxOf(start,it.start)
    val until=minOf(end,it.end)
    if (from<until) Slot(it,from-start,until-start) else null
}

internal enum class Advice { ACCESS, UPDATE, FORMAT, RETRY, LOAD, CERTIFICATE }
internal fun advice(http:Int, code:Int) = when {
    http == 403 || http == 401 -> Advice.ACCESS
    http == 404 || http == 410 -> Advice.UPDATE
    code in 4001..4999 || code in 3001..3999 -> Advice.FORMAT
    code == 2002 -> Advice.LOAD
    else -> Advice.RETRY
}

internal data class PlaybackRecord(val time:Long=0,val delay:Long=0,val height:Int=0,
    val successes:Int=0,val failures:Int=0,val lastFailure:Long=0) {
    fun started(now:Long,ms:Long,pixels:Int) = copy(time=now,delay=ms,height=pixels,
        successes=if (now-time in 0..604800000L) successes+1 else 1)
    fun failed(now:Long) = copy(failures=failures+1,lastFailure=now,successes=0)
    fun confirmed(now:Long) = time>0 && time>lastFailure && now-time in 0..604800000L
    fun reliable(now:Long) = confirmed(now) && successes>=3
    fun encode()=listOf(time,delay,height,successes,failures,lastFailure).joinToString(",")
    companion object {
        fun decode(encoded:String?):PlaybackRecord {
            val p=encoded?.split(',')?.mapNotNull { it.toLongOrNull() }
            return if (p?.size!=6) PlaybackRecord() else PlaybackRecord(p[0],p[1],p[2].toInt(),p[3].toInt(),p[4].toInt(),p[5])
        }
    }
}

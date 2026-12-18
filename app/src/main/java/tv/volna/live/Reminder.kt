package tv.volna.live

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray

internal data class Reminder(val id:String,val name:String,val show:Show) {
    val key get() = id + "/" + show.start

    private fun alarm(context:Context) = PendingIntent.getBroadcast(context,0,
        Intent(context,ReminderReceiver::class.java).setData(Uri.fromParts("efirno",key,null)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun set(context:Context, enabled:Boolean) {
        val manager=context.getSystemService(AlarmManager::class.java)
        val editor=context.getSharedPreferences("alerts",0).edit()
        if(!enabled) {
            manager.cancel(alarm(context))
            editor.remove(key).apply()
            return
        }
        val value=JSONArray(listOf(id,name,show.title,show.start,show.end)).toString()
        editor.putString(key,value).apply()
        val at=maxOf(System.currentTimeMillis()+1500,show.start-300000)
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,alarm(context))
    }

    companion object {
        const val CHANNEL="programmes"
        fun channel(context: Context):Boolean {
            val manager=context.getSystemService(NotificationManager::class.java)
            if(Build.VERSION.SDK_INT>=26) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL,tr("Начало передач", "Programme reminders"),NotificationManager.IMPORTANCE_HIGH))
                if(manager.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE) return false
            }
            return Build.VERSION.SDK_INT<24 || manager.areNotificationsEnabled()
        }

        fun pending(context:Context):List<Reminder> {
            val prefs=context.getSharedPreferences("alerts",0)
            val now=System.currentTimeMillis()
            return prefs.all.mapNotNull { (k,v) ->
                val r=runCatching {
                    val json=JSONArray(v as String)
                    Reminder(json.getString(0),json.getString(1),Show(json.getLong(3),json.getLong(4),json.getString(2)))
                }.getOrNull()
                if(r==null || r.show.end<=now) {prefs.edit().remove(k).apply();null} else r
            }.sortedBy { it.show.start }
        }
    }
}

@Suppress("DEPRECATION")
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        Lang.configure(context)
        val list=Reminder.pending(context)
        if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) {
            list.filter { it.show.start>System.currentTimeMillis() }.forEach {it.set(context,true)}
            return
        }
        val item=list.firstOrNull { it.key==intent.data?.schemeSpecificPart } ?: return
        item.set(context,false)
        if (!Reminder.channel(context)) return
        val link=Intent(context, MainActivity::class.java).putExtra("channel",item.id)
            .setData(intent.data).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(context,0,link,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=(if(Build.VERSION.SDK_INT>=26) Notification.Builder(context,Reminder.CHANNEL)
            else Notification.Builder(context)).setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(item.show.title).setContentText(item.name+"   ·   "+item.show.hours())
            .setContentIntent(open).setAutoCancel(true).build()
        try {
            context.getSystemService(NotificationManager::class.java).notify(item.key.hashCode(),notification)
        } catch (_: SecurityException) { /* Notification access may have been revoked. */ }
    }
}

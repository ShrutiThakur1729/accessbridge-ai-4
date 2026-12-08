package com.accessbridgeai

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.accessbridgeai.data.AuthSession
import com.accessbridgeai.data.ReminderTime
import com.accessbridgeai.data.SessionManager
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

class ReminderNotifications(private val context:Context) {
    private val prefs=context.getSharedPreferences("reminder_alarms",Context.MODE_PRIVATE)
    private val alarms=context.getSystemService(AlarmManager::class.java)
    private fun pending(id:String)=PendingIntent.getBroadcast(context,0,
        Intent(context,ReminderReceiver::class.java).setAction("com.accessbridgeai.REMINDER")
            .setData(Uri.parse("accessbridge://reminder/$id")),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun sync(rows:List<JSONObject>) {
        val owner=AuthSession(context).read()?.optJSONObject("user")?.optString("id") ?: return
        val ids=rows.filter {it.optString("status")=="scheduled"}.map {it.getString("id")}.toSet()
        for(id in prefs.all.keys) if(id !in ids) {alarms.cancel(pending(id));prefs.edit().remove(id).apply()}
        for(row in rows.filter {it.optString("status")=="scheduled"}) {
            val id=row.getString("id")
            // Cache only schedule metadata, never medicine names or doses.
            prefs.edit().putString(id,JSONObject().put("at",ReminderTime.parseInstant(row.getString("scheduled_at")))
                .put("zone",row.getString("timezone")).put("recurrence",row.getString("recurrence")).put("owner",owner).toString()).apply()
            schedule(id)
        }
    }
    fun clear() {for(id in prefs.all.keys) alarms.cancel(pending(id));prefs.edit().clear().apply();NotificationManagerCompat.from(context).cancelAll()}
    fun restore() {for(id in prefs.all.keys) schedule(id)}
    private fun schedule(id:String) {
        val raw=prefs.getString(id,null) ?: return
        val data=JSONObject(raw);var at=data.getLong("at")
        if(data.optString("owner")!=AuthSession(context).read()?.optJSONObject("user")?.optString("id"))return
        val recurrence=data.getString("recurrence")
        val now=System.currentTimeMillis()
        if(at<=now && recurrence=="none") return
        val calendar=Calendar.getInstance(TimeZone.getTimeZone(data.getString("zone"))).apply {timeInMillis=at}
        while(at<=now) {calendar.add(Calendar.DAY_OF_YEAR,if(recurrence=="weekly")7 else 1);at=calendar.timeInMillis}
        prefs.edit().putString(id,data.put("at",at).toString()).apply()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pending(id))
    }
    fun notifyDue(id:String) {
        if(!prefs.contains(id) || AuthSession(context).read()==null)return
        val data=JSONObject(prefs.getString(id,"{}")!!)
        if(data.optString("owner")!=AuthSession(context).read()?.optJSONObject("user")?.optString("id"))return
        val manager=NotificationManagerCompat.from(context)
        if(Build.VERSION.SDK_INT>=26) context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("medication","Medication reminders",NotificationManager.IMPORTANCE_DEFAULT))
        val lang=SessionManager(context).selectedLanguage
        val title=when(lang){"hi"->"दवा की याद";"mr"->"औषधाची आठवण";else->"Medication reminder"}
        val text=when(lang){"hi"->"अपना रिमाइंडर देखने के लिए AccessBridge खोलें।";"mr"->"तुमची आठवण पाहण्यासाठी AccessBridge उघडा.";else->"Open AccessBridge to review your reminder."}
        val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java).putExtra("open_reminders",true),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if(Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            manager.notify(id.hashCode(),NotificationCompat.Builder(context,"medication").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
        if(data.optString("recurrence")=="none")prefs.edit().remove(id).apply() else schedule(id)
    }
}

class ReminderReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val reminders=ReminderNotifications(context)
        if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_TIME_CHANGED || intent.action==Intent.ACTION_TIMEZONE_CHANGED)reminders.restore()
        else intent.data?.lastPathSegment?.let {reminders.notifyDue(it)}
    }
}

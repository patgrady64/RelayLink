package com.pgdevhouse.callerlens

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pgdevhouse.callerlens.data.JournalStore

class JournalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != ACTION) return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) JournalStore(context).setReminderSignature("")
        refresh(context)
    }
    companion object {
        private const val ACTION = "com.pgdevhouse.callerlens.JOURNAL_REMINDER"
        const val OPEN_JOURNAL = "open_journal"
        private const val CHANNEL = "journal_reminders"
        fun refresh(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val pending = PendingIntent.getBroadcast(context, 420, Intent(context, JournalReminderReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            alarms.cancel(pending)
            val now = System.currentTimeMillis()
            val store = JournalStore(context)
            val entries = store.entries().filter { !it.completed && it.reminder > 0 }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Callback reminders", NotificationManager.IMPORTANCE_DEFAULT))
            val allowed = (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) && manager.areNotificationsEnabled()
            val dueEntries = entries.filter { it.reminder <= now }
            val due = dueEntries.size
            val signature = dueEntries.sortedBy { it.id }.joinToString("|") { "${it.id}:${it.reminder}" }
            if (due > 0 && allowed && signature != store.reminderSignature()) {
                val open = PendingIntent.getActivity(context, 421, Intent(context, MainActivity::class.java).putExtra(OPEN_JOURNAL, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_relay_link)
                    .setContentTitle("Callback reminder").setContentText("$due follow-up${if(due == 1) " is" else "s are"} due. Open RelayLink Journal.")
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build()
                try { manager.notify(422, notification); store.setReminderSignature(signature) } catch (_: SecurityException) { }
            } else if (due == 0) { manager.cancel(422); store.setReminderSignature("") }
            entries.filter { it.reminder > now }.minOfOrNull { it.reminder }?.let { next ->
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
        }
    }
}

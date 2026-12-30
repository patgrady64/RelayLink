package com.pgdevhouse.callerlens.messaging

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pgdevhouse.callerlens.MainActivity
import com.pgdevhouse.callerlens.R
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/** Holds only thread IDs and alert type, never message text or numbers. */
internal object DeferredNotifications {
    private const val DEFER = "defer"
    private const val GROUP = "group"
    private const val SKIP_READ = "skip_read"
    private val lock = Any()
    private fun settings(c: Context) = c.getSharedPreferences("relaylink_dnd", Context.MODE_PRIVATE)
    private fun queue(c: Context) = c.getSharedPreferences("relaylink_dnd_queue", Context.MODE_PRIVATE)

    fun option(c: Context, key: String) = settings(c).getBoolean(key, true)
    fun setOption(c: Context, key: String, value: Boolean) {
        settings(c).edit().putBoolean(key, value).apply()
        flush(c)
    }
    val options = listOf(
        Triple(DEFER, "Hold alerts during Do Not Disturb", "Messages still arrive. Alerts wait until Do Not Disturb ends."),
        Triple(GROUP, "Group held alerts", "One summary when several conversations are waiting."),
        Triple(SKIP_READ, "Skip messages already read", "Only alert for unread messages.")
    )

    private fun active(c: Context) = dndActive(c.getSystemService(NotificationManager::class.java).currentInterruptionFilter)

    /** True when the alert was queued and must not be posted now. */
    fun hold(c: Context, threadId: Long, mms: Boolean, protection: ProtectionAction): Boolean {
        if (!option(c, DEFER) || !active(c)) return false
        // commit(): the process may be killed as soon as the receiver finishes.
        val saved = queue(c).edit().putString(threadId.toString(), "$mms,${protection.name}").commit()
        if (saved) schedule(c)
        return saved
    }

    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 7001,
        Intent(c, DndStateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    // Fallback for a killed app. Inexact: Android may run it later than 15 minutes.
    private fun schedule(c: Context) = c.getSystemService(AlarmManager::class.java)
        .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 15 * 60_000L, alarm(c))

    fun flush(context: Context, done: () -> Unit = {}) {
        val c = context.applicationContext
        thread {
            try { synchronized(lock) { deliver(c) } }
            catch (_: Exception) { if (queue(c).all.isNotEmpty()) schedule(c) }
            finally { done() }
        }
    }

    private class Held(val threadId: Long, val mms: Boolean, val protection: ProtectionAction, val rows: List<SmsRow>)

    private fun deliver(c: Context) {
        val entries = queue(c).all
        if (entries.isEmpty()) return
        if (option(c, DEFER) && active(c)) { schedule(c); return }
        if (!smsReady(c)) { schedule(c); return }
        val held = mutableListOf<Held>()
        var retry = false
        for ((key, value) in entries) {
            val id = key.toLongOrNull()
            val parts = (value as? String)?.split(',')
            val protection = ProtectionAction.entries.firstOrNull { it.name == parts?.getOrNull(1) }
            if (id == null || protection == null) { queue(c).edit().remove(key).apply(); continue }
            val rows = runCatching { runBlocking { SmsRepository(c).rows(id) } }.getOrNull()
            if (rows == null) { retry = true; continue }
            val wanted = rows.filter { it.incoming && (!option(c, SKIP_READ) || !it.read) }
            val muted = ConversationPreferences(c).get(id).muted
            if (wanted.isEmpty() || muted) queue(c).edit().remove(key).apply()
            else held += Held(id, parts!![0].toBoolean(), protection, wanted)
        }
        val grouped = held.filter { it.protection == ProtectionAction.ALLOW }
        val summarize = option(c, GROUP) && grouped.size > 1
        if (summarize) postSummary(c, grouped)
        for (item in held) {
            if (!summarize || item !in grouped) {
                val latest = item.rows.maxBy { it.date }
                val preview = if (item.mms) multimediaPreview(latest.body, latest.hasPhoto,
                    latest.attachmentTypes.any { it.startsWith("video/") }) else smsPreview(latest.body)
                smsNotification(c, item.threadId, mms = item.mms, sender = latest.sender, preview = preview,
                    replyAddress = latest.address, held = item.protection)
            }
            queue(c).edit().remove(item.threadId.toString()).apply()
        }
        if (retry) schedule(c)
    }

    // Counts only, so no sender or text can leak past preview settings.
    private fun postSummary(c: Context, held: List<Held>) {
        val manager = ensureMessageChannels(c)
        val unread = held.sumOf { item -> item.rows.count { !it.read }.coerceAtLeast(1) }
        val text = "$unread messages in ${held.size} conversations"
        val open = PendingIntent.getActivity(c, 7002, Intent(c, MainActivity::class.java)
            .putExtra(OPEN_MESSAGES, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            manager.notify(7002, NotificationCompat.Builder(c, SMS_CHANNEL).setSmallIcon(R.drawable.ic_dial_space)
                .setContentTitle("DialSpace").setContentText(text).setContentIntent(open).setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE).build())
        }
    }
}

/** Runs for the fallback alarm, after restart, and for live Do Not Disturb changes. */
class DndStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        DeferredNotifications.flush(context) { pending.finish() }
    }
}

class DialSpaceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, DndStateReceiver(),
            IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        DeferredNotifications.flush(this)
    }
}

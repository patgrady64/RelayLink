package com.pgdevhouse.callerlens.messaging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.Manifest
import android.provider.Telephony
import android.util.Log
import com.pgdevhouse.callerlens.hasPermission
import java.text.DateFormat
import java.util.Date

// Local and metadata-only. Never record addresses, message text, PDUs or URLs.
internal object ReceptionDiagnostics {
    private val keys = listOf("SMS_DELIVER", "SMS_RECEIVED", "SMS save", "MMS push", "MMS stage", "SMS send", "MMS send")
    private fun prefs(context: Context) = context.getSharedPreferences("reception_diagnostics", Context.MODE_PRIVATE)
    @Synchronized fun record(context: Context, key: String, detail: String) {
        if (!nativeSmsBuild(context) || key !in keys) return
        val p = prefs(context)
        p.edit().putInt("$key.count", p.getInt("$key.count", 0) + 1)
            .putLong("$key.time", System.currentTimeMillis()).putString("$key.detail", detail).apply()
        if (messagingLabAvailable(context)) Log.i("DialSpaceReceive", "$key: $detail")
    }
    @Synchronized fun snapshot(context: Context): String {
        val p = prefs(context)
        val pkg = Telephony.Sms.getDefaultSmsPackage(context)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "unknown"
        return buildString {
            appendLine("DialSpace reception diagnostics · $version")
            appendLine("Default SMS package: ${pkg ?: "unknown"}")
            appendLine("SMS role: ${holdsSmsRole(context)}")
            appendLine("SMS SIM selected: ${android.telephony.SubscriptionManager.isValidSubscriptionId(defaultMmsSubscription())}")
            appendLine("Notifications enabled: ${context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()}")
            smsPermissions.forEach { appendLine("${it.substringAfterLast('.')}: ${hasPermission(context, it)}") }
            keys.forEach { key ->
                val time = p.getLong("$key.time", 0)
                val count = p.getInt("$key.count", 0)
                appendLine("$key: $count · ${if (time == 0L) "Not observed" else DateFormat.getDateTimeInstance().format(Date(time)) + " · " + p.getString("$key.detail", "")}")
            }
        }.trimEnd()
    }
    @Synchronized fun reset(context: Context) { prefs(context).edit().clear().apply() }
}

// Observe the secondary platform broadcast, but never insert or notify from it.
// The default app's SMS_DELIVER receiver remains the sole inbox writer.
class SmsReceptionProbe : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !holdsSmsRole(context) || !hasPermission(context, Manifest.permission.RECEIVE_SMS)) return
        ReceptionDiagnostics.record(context, "SMS_RECEIVED", "Android secondary SMS broadcast observed")
    }
}

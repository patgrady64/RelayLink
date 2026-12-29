package com.pgdevhouse.callerlens.messaging

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.pgdevhouse.callerlens.data.MessageNotificationSettings
import com.pgdevhouse.callerlens.data.PersonalizationStore

internal const val SPAM_WARNING_CHANNEL = "caller_lens_spam_warnings"
internal const val SPAM_REVIEW_CHANNEL = "caller_lens_spam_review"
internal const val OPEN_SPAM = "caller_lens_open_spam"

/** Coordinate only preference writes and final notification posting; no provider work under this gate. */
internal object MessageNotificationGate { val lock = Any() }

internal fun ensureMessageChannels(context: Context): NotificationManager {
    val manager = context.getSystemService(NotificationManager::class.java)
    // Keep the prior ID and never recreate, delete or overwrite user's channel controls.
    if (manager.getNotificationChannel(SMS_CHANNEL) == null) {
        manager.createNotificationChannel(NotificationChannel(SMS_CHANNEL, "Text messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Ordinary incoming SMS and MMS"
        })
    }
    if (manager.getNotificationChannel(SPAM_WARNING_CHANNEL) == null) {
        val existing = manager.getNotificationChannel(SMS_CHANNEL)
        // First-time warning channel inherits existing message alert choices, including silence.
        manager.createNotificationChannel(NotificationChannel(SPAM_WARNING_CHANNEL, "Suspicious message warnings",
            existing?.importance ?: NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Messages retained in the inbox with a possible spam warning"
            if (existing != null) {
                setSound(existing.sound, existing.audioAttributes)
                existing.vibrationPattern?.let { vibrationPattern = it }
                enableVibration(existing.shouldVibrate())
            }
        })
    }
    if (manager.getNotificationChannel(SPAM_REVIEW_CHANNEL) == null) {
        manager.createNotificationChannel(NotificationChannel(SPAM_REVIEW_CHANNEL, "Spam inbox alerts", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Optional private alerts for conversations moved to Spam"
            setSound(null, null)
            enableVibration(false)
        })
    }
    return manager
}

/** Android owns immutable channel alert behavior; open the exact native category. */
internal fun openMessageChannelSettings(context: Context, channel: String): Boolean = runCatching {
    require(channel in listOf(SMS_CHANNEL, SPAM_WARNING_CHANNEL, SPAM_REVIEW_CHANNEL))
    ensureMessageChannels(context)
    context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, channel)
    })
    true
}.getOrDefault(false)

internal fun updateMessageNotifications(context: Context, settings: MessageNotificationSettings) = synchronized(MessageNotificationGate.lock) {
    PersonalizationStore(context).setNotifications(settings)
    // Redact old notifications immediately when privacy is tightened. Never cancel call/reminder notifications.
    val manager = context.getSystemService(NotificationManager::class.java)
    runCatching {
        manager.activeNotifications.filter { active ->
            val channel = active.notification.channelId
            (!settings.previews && channel in listOf(SMS_CHANNEL, SPAM_WARNING_CHANNEL)) ||
                (!settings.warnings && channel == SPAM_WARNING_CHANNEL) ||
                (!settings.reviewAlerts && channel == SPAM_REVIEW_CHANNEL)
        }.forEach { manager.cancel(it.tag, it.id) }
    }
}

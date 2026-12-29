package com.pgdevhouse.callerlens.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class PersonalizationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("caller_lens_settings", Context.MODE_PRIVATE)
    companion object {
        private val changes = MutableStateFlow(0L)
        val revision = changes.asStateFlow()
        private val lock = Any()
    }
    fun appearance(): AppearanceSettings = synchronized(lock) {
        // Existing installations retain their explicit Midnight/Glacier selection.
        val legacy = if (prefs.getBoolean("dark_mode", true)) ThemeMode.DARK else ThemeMode.LIGHT
        AppearanceSettings(enumPreference(prefs.getString("theme_mode", null), legacy),
            enumPreference(prefs.getString("accent_style", null), AccentStyle.BLUE),
            enumPreference(prefs.getString("bubble_style", null), BubbleStyle.ACCENT),
            enumPreference(prefs.getString("message_text_size", null), MessageTextSize.NORMAL),
            enumPreference(prefs.getString("conversation_density", null), ConversationDensity.COMFORTABLE))
    }
    fun setAppearance(value: AppearanceSettings) = synchronized(lock) {
        prefs.edit().putString("theme_mode", value.theme.name).putString("accent_style", value.accent.name)
            .putString("bubble_style", value.bubbles.name).putString("message_text_size", value.textSize.name)
            .putString("conversation_density", value.density.name).apply()
        changes.value++
    }
    fun notifications(): MessageNotificationSettings = synchronized(lock) {
        MessageNotificationSettings(prefs.getBoolean("message_previews", true),
            prefs.getBoolean("spam_warning_notifications", true), prefs.getBoolean("spam_review_notifications", false))
    }
    fun setNotifications(value: MessageNotificationSettings) = synchronized(lock) {
        prefs.edit().putBoolean("message_previews", value.previews).putBoolean("spam_warning_notifications", value.warnings)
            .putBoolean("spam_review_notifications", value.reviewAlerts).apply()
        changes.value++
    }
}

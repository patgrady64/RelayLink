package com.pgdevhouse.callerlens.data

enum class ThemeMode(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }
enum class AccentStyle(val label: String) { BLUE("Blue"), TEAL("Teal"), VIOLET("Violet"), AMBER("Amber"), ROSE("Rose") }
enum class BubbleStyle(val label: String) { ACCENT("Accent"), NEUTRAL("Neutral"), MINT("Mint"), LAVENDER("Lavender"), SKY("Sky") }
enum class MessageTextSize(val label: String, val scale: Float) { SMALL("Small", .9f), NORMAL("Normal", 1f), LARGE("Large", 1.15f), EXTRA_LARGE("Extra large", 1.3f) }
enum class ConversationDensity(val label: String) { COMFORTABLE("Comfortable"), COMPACT("Compact") }
data class AppearanceSettings(
    val theme: ThemeMode = ThemeMode.DARK, val accent: AccentStyle = AccentStyle.BLUE,
    val bubbles: BubbleStyle = BubbleStyle.ACCENT, val textSize: MessageTextSize = MessageTextSize.NORMAL,
    val density: ConversationDensity = ConversationDensity.COMFORTABLE
) {
    fun dark(systemDark: Boolean) = when (theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> systemDark }
}
data class MessageNotificationSettings(val previews: Boolean = true, val warnings: Boolean = true, val reviewAlerts: Boolean = false)

internal inline fun <reified T : Enum<T>> enumPreference(value: String?, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == value } ?: fallback

internal fun notificationShowsPreview(global: MessageNotificationSettings, hideForThread: Boolean, deliveryIssue: Boolean): Boolean =
    deliveryIssue || (global.previews && !hideForThread)

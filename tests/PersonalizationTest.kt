package com.pgdevhouse.callerlens.messaging

import com.pgdevhouse.callerlens.data.*

fun main() {
    var count = 0
    fun test(label: String, result: Boolean) { check(result) { label }; count++; println("PASS: $label") }
    val defaults = AppearanceSettings()
    test("Default appearance stays dark and blue", defaults.theme == ThemeMode.DARK && defaults.accent == AccentStyle.BLUE)
    test("Dark ignores light system setting", defaults.dark(false))
    test("Light ignores dark system setting", !defaults.copy(theme = ThemeMode.LIGHT).dark(true))
    test("System follows dark configuration", defaults.copy(theme = ThemeMode.SYSTEM).dark(true))
    test("System follows light configuration", !defaults.copy(theme = ThemeMode.SYSTEM).dark(false))
    test("Unknown saved choice falls back safely", enumPreference("unknown", ThemeMode.DARK) == ThemeMode.DARK)
    test("Prior light preference can be retained", enumPreference(null, ThemeMode.LIGHT) == ThemeMode.LIGHT)
    test("Saved valid choices parse", enumPreference("TEAL", AccentStyle.BLUE) == AccentStyle.TEAL)
    test("All accent choices unique and valid", AccentStyle.entries.map { it.name }.distinct().size == 5)
    test("All bubble choices unique and valid", BubbleStyle.entries.map { it.name }.distinct().size == 5)
    test("Message font choices monotonically increase", MessageTextSize.entries.zipWithNext().all { (a,b) -> a.scale < b.scale })
    test("Density changes without changing other preferences", defaults.copy(density = ConversationDensity.COMPACT).copy(density = ConversationDensity.COMFORTABLE) == defaults)
    val notifications = MessageNotificationSettings()
    test("Existing preview and warning behavior preserved", notifications.previews && notifications.warnings && !notifications.reviewAlerts)
    test("Default notification shows preview", notificationShowsPreview(notifications, false, false))
    test("Per-thread privacy overrides global previews", !notificationShowsPreview(notifications, true, false))
    test("Global privacy hides preview even if conversation permits it", !notificationShowsPreview(notifications.copy(previews = false), false, false))
    test("Delivery failure still provides generic diagnostic notice", notificationShowsPreview(notifications.copy(previews = false), true, true))
    test("New preview privacy bit preserves every other bit", (0..31).all { ConversationSettings.fromFlags(it).flags() == it })
    val existing = ConversationSettings(pinned = true, favorite = true, archived = true, muted = true)
    test("Existing saved flags remain compatible", ConversationSettings.fromFlags(15) == existing)
    test("Hidden preview can toggle independently", existing.copy(hidePreview = true).flags() == 31 && existing.copy(hidePreview = true).copy(hidePreview = false) == existing)
    println("$count personalization model checks passed")
}

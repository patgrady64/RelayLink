package com.pgdevhouse.callerlens

import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pgdevhouse.callerlens.data.*
import com.pgdevhouse.callerlens.messaging.*
import com.pgdevhouse.callerlens.ui.theme.*

private enum class SettingsSection(val label: String) {
    HOME("Settings"), APPEARANCE("Appearance"), CALLING("Calling"), MESSAGING("Messaging"), NOTIFICATIONS("Notifications"),
    PRIVACY("Privacy"), ABOUT("About DialSpace"), LOOKUP("Deep Lookup data packs"), RELEASE("What's new"), LICENSES("Open-source licenses"), POLICY("Privacy information")
}

private data class AppIdentity(val version: String, val build: Long)
private fun installedIdentity(context: Context): AppIdentity = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    AppIdentity(info.versionName ?: "Unknown", info.longVersionCode)
}.getOrDefault(AppIdentity("Unknown", 0))
private fun assetText(context: Context, filename: String): String = runCatching {
    context.assets.open("about/$filename").bufferedReader().use { it.readText() }
}.getOrDefault("This information is unavailable in this build.")
private const val INQUIRY_EMAIL = "pgdevhouse@gmail.com"
private fun openIntent(context: Context, intent: Intent): Boolean = runCatching {
    context.startActivity(intent); true
}.getOrDefault(false)
private fun copyText(context: Context, label: String, value: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
private fun openWebsite(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme == "https" && !uri.host.isNullOrBlank()) {
        if (!openIntent(context, Intent(Intent.ACTION_VIEW, uri))) Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
    }
}
private fun diagnosticsText(context: Context): String {
    val identity = installedIdentity(context)
    return buildString {
        appendLine("DialSpace ${identity.version} · build ${identity.build}")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        if (nativeSmsBuild(context)) appendLine(runCatching { ReceptionDiagnostics.snapshot(context) }.getOrDefault("Reception diagnostics unavailable"))
        else appendLine("SMS is unavailable on this device.")
    }.trimEnd()
}

@Composable
private fun SettingsTile(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    val supporting: (@Composable () -> Unit)? = if (subtitle != null) { { Text(subtitle) } } else null
    ListItem(modifier = Modifier.clickable(onClick = onClick), headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = supporting,
        leadingContent = {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        }, trailingContent = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
}
/** Show the actual Android role state; a button requests the role, never
 * optimistically toggles a DialSpace-only preference. */
@Composable
private fun DefaultAppRow(
    icon: ImageVector, title: String, status: String, isDefault: Boolean,
    onMakeDefault: (() -> Unit)?
) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(status) },
        leadingContent = {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        },
        trailingContent = {
            if (isDefault) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Default app selected", tint = MaterialTheme.colorScheme.primary)
            } else if (onMakeDefault != null) {
                TextButton(onClick = onMakeDefault,
                    modifier = Modifier.semantics { contentDescription = "Set DialSpace as ${title.lowercase()}" }) {
                    Text("Set default")
                }
            }
        }
    )
}

@Composable
private fun SmsDefaultSetting(
    nativeAvailable: Boolean, roleAvailable: Boolean, isDefault: Boolean, ready: Boolean,
    onMakeDefault: () -> Unit, onGrantPermissions: () -> Unit
) {
    val status = when {
        isDefault && ready -> "DialSpace is the default"
        isDefault -> "Default · SMS permissions needed"
        !nativeAvailable -> "SMS is unavailable on this device"
        !roleAvailable -> "SMS role unavailable on this device"
        else -> "DialSpace is not the default"
    }
    DefaultAppRow(Icons.Default.Message, "Default SMS app", status, isDefault,
        onMakeDefault = if (nativeAvailable && roleAvailable && !isDefault) onMakeDefault else null)
    if (isDefault && !ready) {
        TextButton(onClick = onGrantPermissions, modifier = Modifier.padding(start = 12.dp)) {
            Text("Allow SMS permissions")
        }
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title) }, supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) })
}
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(content = content)
    }
}
@Composable
private fun <T> ChoiceChips(title: String, values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value -> FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label(value)) }) }
    }
}

@Composable
internal fun DialSpaceSettings(
    modifier: Modifier = Modifier, appearance: AppearanceSettings, onAppearance: (AppearanceSettings) -> Unit,
    defaultDialer: Boolean, permissionsGranted: Boolean, fullScreenAllowed: Boolean,
    keepScreenOn: Boolean, onKeepScreenOn: (Boolean) -> Unit,
    keypadSearch: Boolean, onKeypadSearch: (Boolean) -> Unit,
    onDefaultPhone: () -> Unit, onPermissions: () -> Unit, onFullScreen: () -> Unit,
    onVoicemail: () -> Unit, onMessages: () -> Unit, onProtection: () -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val roleManager = remember(context) { context.getSystemService(RoleManager::class.java) }
    val nativeSmsAvailable = nativeSmsBuild(context)
    val phoneRoleAvailable = roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)
    var smsRoleAvailable by remember(context) { mutableStateOf(nativeSmsAvailable && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) }
    var defaultSms by remember(context) { mutableStateOf(holdsSmsRole(context)) }
    var smsAccessReady by remember(context) { mutableStateOf(smsReady(context)) }
    var smsWarning by rememberSaveable { mutableStateOf(false) }
    fun refreshSmsAccess() {
        smsRoleAvailable = nativeSmsAvailable && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)
        defaultSms = holdsSmsRole(context)
        smsAccessReady = smsReady(context)
    }
    val smsRoleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshSmsAccess()
    }
    val smsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshSmsAccess()
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshSmsAccess()
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    val onDefaultSms: () -> Unit = {
        refreshSmsAccess()
        if (smsRoleAvailable && !defaultSms) smsWarning = true
    }
    val onSmsPermissions: () -> Unit = {
        // Restricted permissions may be requested only after Android grants the role.
        if (holdsSmsRole(context)) smsPermissionLauncher.launch(smsPermissions)
        else refreshSmsAccess()
    }
    val manageDefaultApps: () -> Unit = {
        if (!openIntent(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) {
            Toast.makeText(context, "Android default app settings are unavailable.", Toast.LENGTH_SHORT).show()
        }
    }
    if (smsWarning) {
        AlertDialog(
            onDismissRequest = { smsWarning = false },
            title = { Text("Set DialSpace as default SMS app?") },
            text = { Text("DialSpace will receive your texts and picture messages. RCS is unsupported. Carrier compatibility varies and incoming MMS may be lost if delivery fails. Test a text and a picture in both directions before relying on it. You can switch back in Android settings.") },
            confirmButton = {
                TextButton(onClick = {
                    smsWarning = false
                    refreshSmsAccess()
                    if (smsRoleAvailable && !defaultSms) {
                        runCatching {
                            smsRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))
                        }.onFailure {
                            Toast.makeText(context, "Couldn't open the Android SMS role chooser.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("Continue to Android") }
            },
            dismissButton = { TextButton(onClick = { smsWarning = false }) { Text("Cancel") } }
        )
    }
    val identity = remember(context) { installedIdentity(context) }
    var pageName by rememberSaveable { mutableStateOf(SettingsSection.HOME.name) }
    val page = runCatching { SettingsSection.valueOf(pageName) }.getOrDefault(SettingsSection.HOME)
    var policyParent by rememberSaveable { mutableStateOf(SettingsSection.ABOUT.name) }
    fun go(target: SettingsSection) {
        if (target == SettingsSection.POLICY) policyParent = page.name
        pageName = target.name
    }
    fun back() = go(when (page) {
        SettingsSection.POLICY -> runCatching { SettingsSection.valueOf(policyParent) }.getOrDefault(SettingsSection.ABOUT)
        SettingsSection.RELEASE, SettingsSection.LICENSES -> SettingsSection.ABOUT
        SettingsSection.LOOKUP -> SettingsSection.CALLING
        else -> SettingsSection.HOME
    })
    BackHandler(enabled = page != SettingsSection.HOME) { back() }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page != SettingsSection.HOME) IconButton(onClick = { back() }) { Icon(Icons.Default.ArrowBack, "Back to settings") }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(page.label, style = MaterialTheme.typography.headlineMedium)
                if (page == SettingsSection.HOME) Text("Make DialSpace yours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        key(page) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (page) {
                    SettingsSection.HOME -> {
                        SettingsGroup {
                            Text("Default apps", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
                            DefaultAppRow(Icons.Default.Phone, "Default Phone app",
                                if (defaultDialer) "DialSpace is the default" else if (phoneRoleAvailable) "DialSpace is not the default" else "Phone role unavailable on this device",
                                defaultDialer, if (phoneRoleAvailable && !defaultDialer) onDefaultPhone else null)
                            HorizontalDivider()
                            SmsDefaultSetting(nativeSmsAvailable, smsRoleAvailable, defaultSms, smsAccessReady, onDefaultSms, onSmsPermissions)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Settings, "Manage Android defaults", "Change either app at any time", manageDefaultApps)
                        }
                        if (!permissionsGranted || !fullScreenAllowed) {
                            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Finish setup", style = MaterialTheme.typography.titleMedium)
                                    if (!permissionsGranted) TextButton(onClick = onPermissions) { Text("Grant phone and contacts permissions") }
                                    if (!fullScreenAllowed) TextButton(onClick = onFullScreen) { Text("Allow full-screen calls") }
                                }
                            }
                        }
                        SettingsGroup {
                            SettingsTile(Icons.Default.Palette, "Appearance", "${appearance.theme.label} · ${appearance.accent.label}") { go(SettingsSection.APPEARANCE) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Call, "Calling", "Dialer, voicemail and caller lookup") { go(SettingsSection.CALLING) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Message, "Messaging", "SMS, MMS and conversation preferences") { go(SettingsSection.MESSAGING) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Notifications, "Notifications", "Sounds, vibration and previews") { go(SettingsSection.NOTIFICATIONS) }
                        }
                        ProtectionEntryCard(onClick = onProtection)
                        SettingsGroup {
                            SettingsTile(Icons.Default.Lock, "Privacy", "Permissions and data information") { go(SettingsSection.PRIVACY) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Info, "About DialSpace", "Version ${identity.version} · build ${identity.build}") { go(SettingsSection.ABOUT) }
                        }
                    }
                    SettingsSection.APPEARANCE -> AppearancePanel(appearance, onAppearance)
                    SettingsSection.CALLING -> {
                        SettingsGroup {
                            SettingsSwitch("Keep screen on during calls", "Prevent display sleep during a call.", keepScreenOn, onKeepScreenOn)
                            HorizontalDivider()
                            SettingsSwitch("Search contacts on keypad", "Match contacts while typing. Turn off for direct dialing.", keypadSearch, onKeypadSearch)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Voicemail, "Voicemail", "Mailbox and call setup", onVoicemail)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Search, "Deep Lookup data packs", "Manage offline caller lookup data") { go(SettingsSection.LOOKUP) }
                            HorizontalDivider()
                            DefaultAppRow(Icons.Default.Phone, "Default Phone app",
                                if (defaultDialer) "DialSpace is the default" else if (phoneRoleAvailable) "DialSpace is not the default" else "Phone role unavailable on this device",
                                defaultDialer, if (phoneRoleAvailable && !defaultDialer) onDefaultPhone else null)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Settings, "Manage Android defaults", null, manageDefaultApps)
                            if (!fullScreenAllowed) SettingsTile(Icons.Default.Fullscreen, "Incoming-call display", "Allow full-screen incoming calls", onFullScreen)
                        }
                    }
                    SettingsSection.MESSAGING -> {
                        SettingsGroup {
                            SmsDefaultSetting(nativeSmsAvailable, smsRoleAvailable, defaultSms, smsAccessReady, onDefaultSms, onSmsPermissions)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Settings, "Manage Android defaults", null, manageDefaultApps)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Message, "Open Messages", if (smsAccessReady) "View texts and pictures" else "Set up messaging", onMessages)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.FormatSize, "Message appearance", "Bubble colors, text size and density") { go(SettingsSection.APPEARANCE) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Notifications, "Notification preferences", "Previews, warning alerts and sounds") { go(SettingsSection.NOTIFICATIONS) }
                        }
                        Text("For per-conversation pin, favorite, archive, mute or preview settings, open a chat and choose Conversation details.", style = MaterialTheme.typography.bodySmall)
                        Text("Group MMS may need your own cellular number. In Messages, open the menu and choose Group messaging setup. RCS is unsupported.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SettingsSection.NOTIFICATIONS -> NotificationPanel()
                    SettingsSection.PRIVACY -> {
                        SettingsGroup {
                            SettingsTile(Icons.Default.Security, "Android app permissions", "Review granted access") {
                                openIntent(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                            }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.VisibilityOff, "Notification privacy", "Hide sender and message previews") { go(SettingsSection.NOTIFICATIONS) }
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Shield, "Protection Center", "Local spam rules and blocked numbers", onProtection)
                            HorizontalDivider()
                            SettingsTile(Icons.Default.Description, "Privacy information", "Current development preview") { go(SettingsSection.POLICY) }
                        }
                    }
                    SettingsSection.ABOUT -> AboutPanel(identity, { go(SettingsSection.RELEASE) }, { go(SettingsSection.POLICY) }, { go(SettingsSection.LICENSES) })
                    SettingsSection.RELEASE -> Text(remember { assetText(context, "release_notes.txt") }, style = MaterialTheme.typography.bodyMedium)
                    SettingsSection.POLICY -> Text(remember { assetText(context, "privacy.txt") }, style = MaterialTheme.typography.bodyMedium)
                    SettingsSection.LICENSES -> {
                        Text(remember { assetText(context, "third_party.txt") }, style = MaterialTheme.typography.bodyMedium)
                        HorizontalDivider()
                        Text(remember { assetText(context, "apache-2.0.txt") }, style = MaterialTheme.typography.bodySmall)
                    }
                    SettingsSection.LOOKUP -> DeepLookupSettings()
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun AppearancePanel(appearance: AppearanceSettings, onAppearance: (AppearanceSettings) -> Unit) {
    val dark = LocalDialSpaceDark.current
    val bubble = outgoingBubbleColors()
    val compact = appearance.density == ConversationDensity.COMPACT
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 12.dp)) {
            Text("Live conversation preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant, shape = RoundedCornerShape(5.dp, 18.dp, 18.dp, 18.dp)) {
                Text("Hey, how's it going?", Modifier.padding(12.dp), style = messageBodyStyle())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(color = bubble.first, contentColor = bubble.second, shape = RoundedCornerShape(18.dp, 5.dp, 18.dp, 18.dp)) {
                    Text("Great! Talk soon.", Modifier.padding(12.dp), style = messageBodyStyle())
                }
            }
        }
    }
    ChoiceChips("Theme", ThemeMode.entries, appearance.theme, { it.label }) { onAppearance(appearance.copy(theme = it)) }
    Text("Accent color", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AccentStyle.entries.forEach { accent ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onAppearance(appearance.copy(accent = accent)) }) {
                Surface(shape = CircleShape, color = accentSwatch(accent, dark), modifier = Modifier.size(46.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (accent == appearance.accent) Icon(Icons.Default.Check, "Selected", tint = if (dark) Color.Black else Color.White)
                    }
                }
                Text(accent.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 5.dp))
            }
        }
    }
    ChoiceChips("Outgoing message bubbles", BubbleStyle.entries, appearance.bubbles, { it.label }) { onAppearance(appearance.copy(bubbles = it)) }
    ChoiceChips("Message text size", MessageTextSize.entries, appearance.textSize, { it.label }) { onAppearance(appearance.copy(textSize = it)) }
    ChoiceChips("Conversation layout", ConversationDensity.entries, appearance.density, { it.label }) { onAppearance(appearance.copy(density = it)) }
    OutlinedButton(onClick = { onAppearance(AppearanceSettings()) }, modifier = Modifier.fillMaxWidth()) { Text("Reset appearance") }
}

@Composable
private fun NotificationPanel() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val store = remember(context) { PersonalizationStore(context) }
    val revision by PersonalizationStore.revision.collectAsState()
    val state = remember(revision) { store.notifications() }
    var channelRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) channelRevision++ }
        lifecycle.lifecycle.addObserver(listener)
        onDispose { lifecycle.lifecycle.removeObserver(listener) }
    }
    val manager = remember(channelRevision) { ensureMessageChannels(context) }
    fun channelLabel(id: String): String {
        val channel = manager.getNotificationChannel(id) ?: return "Managed by Android"
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return "Off in Android settings"
        return "${if (channel.sound == null) "Silent" else "Sound on"} · ${if (channel.shouldVibrate()) "Vibration on" else "Vibration off"}"
    }
    fun openChannel(id: String) {
        if (!openMessageChannelSettings(context, id)) Toast.makeText(context, "Notification settings unavailable", Toast.LENGTH_SHORT).show()
    }
    var dndRevision by remember { mutableIntStateOf(0) }
    SettingsGroup {
        DeferredNotifications.options.forEach { (key, title, detail) ->
            val checked = remember(dndRevision) { DeferredNotifications.option(context, key) }
            SettingsSwitch(title, detail, checked) { DeferredNotifications.setOption(context, key, it); dndRevision++ }
        }
    }
    SettingsGroup {
        SettingsSwitch("Show message previews", "Show the sender and text in private notifications. Lock-screen visibility is managed by Android.", state.previews) {
            updateMessageNotifications(context, state.copy(previews = it))
        }
        HorizontalDivider()
        SettingsSwitch("Suspicious message alerts", "Notify when a suspicious message remains in the inbox.", state.warnings) {
            updateMessageNotifications(context, state.copy(warnings = it))
        }
        HorizontalDivider()
        SettingsSwitch("Spam inbox alerts", "Optional generic alert when a conversation enters Spam. No sender or message text.", state.reviewAlerts) {
            updateMessageNotifications(context, state.copy(reviewAlerts = it))
        }
    }
    Text("Sound & vibration", style = MaterialTheme.typography.titleMedium)
    SettingsGroup {
        SettingsTile(Icons.Default.Notifications, "Text messages", channelLabel(SMS_CHANNEL)) { openChannel(SMS_CHANNEL) }
        HorizontalDivider()
        SettingsTile(Icons.Default.Warning, "Suspicious message warnings", channelLabel(SPAM_WARNING_CHANNEL)) { openChannel(SPAM_WARNING_CHANNEL) }
        HorizontalDivider()
        SettingsTile(Icons.Default.Shield, "Spam inbox alerts", channelLabel(SPAM_REVIEW_CHANNEL)) { openChannel(SPAM_REVIEW_CHANNEL) }
        HorizontalDivider()
        SettingsTile(Icons.Default.Settings, "All notification categories", if (manager.areNotificationsEnabled()) "Manage in Android" else "Notifications disabled in Android") {
            openIntent(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    Text("Android controls sound, vibration, notification permissions and lock-screen display. Muted conversations stay muted even when spam alerts are enabled.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun AboutPanel(identity: AppIdentity, onRelease: () -> Unit, onPrivacy: () -> Unit, onLicenses: () -> Unit) {
    val context = LocalContext.current
    val website = remember(context) { assetText(context, "website_url.txt").trim() }
    var report by rememberSaveable { mutableStateOf(false) }
    if (report) BugReportDialog(onClose = { report = false })
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_dial_space), "DialSpace logo", Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("Developed by PGDevHouse", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp)) {
                Text("Version ${identity.version} · build ${identity.build}", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    SettingsGroup {
        SettingsTile(Icons.Default.History, "What's new", "Release notes", onRelease)
        HorizontalDivider()
        SettingsTile(Icons.Default.Language, "Developer website", website) { openWebsite(context, website) }
        HorizontalDivider()
        SettingsTile(Icons.Default.Shield, "Privacy information", "How this preview handles data", onPrivacy)
        HorizontalDivider()
        SettingsTile(Icons.Default.Description, "Open-source licenses", "Third-party libraries", onLicenses)
    }
    SettingsGroup {
        SettingsTile(Icons.Default.BugReport, "Report a bug", "Review and open an email draft") { report = true }
        HorizontalDivider()
        SettingsTile(Icons.Default.ContentCopy, "Copy diagnostic information", "Version, device and reception status") { copyText(context, "DialSpace diagnostics", diagnosticsText(context)) }
    }
    Text("© 2026 PGDevHouse", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun BugReportDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var details by rememberSaveable { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable { mutableStateOf(true) }
    val diagnostics = remember { diagnosticsText(context) }
    fun reportBody() = buildString {
        appendLine("What happened:")
        appendLine(details.ifBlank { "(Describe what happened.)" })
        appendLine()
        appendLine("Expected behavior:")
        appendLine()
        appendLine("Steps to reproduce:")
        if (includeDiagnostics) { appendLine(); appendLine(diagnostics) }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Report a bug") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("To: $INQUIRY_EMAIL", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(details, { details = it }, Modifier.fillMaxWidth(), label = { Text("Describe the problem") }, minLines = 3, maxLines = 6)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeDiagnostics, onCheckedChange = { includeDiagnostics = it })
                    Text("Include diagnostic information")
                }
                if (includeDiagnostics) Text(diagnostics, style = MaterialTheme.typography.bodySmall)
                Text("Review your report before sending. Don't include private messages, numbers or verification codes.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { copyText(context, "DialSpace bug report", reportBody()) }, modifier = Modifier.fillMaxWidth()) { Text("Copy report") }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$INQUIRY_EMAIL")).apply {
                    putExtra(Intent.EXTRA_SUBJECT, "DialSpace ${installedIdentity(context).version} bug report")
                    putExtra(Intent.EXTRA_TEXT, reportBody())
                }
                if (openIntent(context, mail)) onClose()
                else Toast.makeText(context, "No email app found. Copy the report instead.", Toast.LENGTH_LONG).show()
            }) { Text("Open email") }
        }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

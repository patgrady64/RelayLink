package com.pgdevhouse.callerlens

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import com.pgdevhouse.callerlens.data.PersonalizationStore
import com.pgdevhouse.callerlens.data.AppearanceSettings
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Voicemail
import com.pgdevhouse.callerlens.data.ContactsRepository
import com.pgdevhouse.callerlens.data.PhoneContact
import com.pgdevhouse.callerlens.data.DialSearch
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pgdevhouse.callerlens.data.BlockedNumberItem
import com.pgdevhouse.callerlens.data.BlockedNumberRepository
import com.pgdevhouse.callerlens.data.CallLogRepository
import com.pgdevhouse.callerlens.data.CallHistoryEntry
import com.pgdevhouse.callerlens.data.fallbackCallerName
import com.pgdevhouse.callerlens.data.NumberStats
import com.pgdevhouse.callerlens.data.RecentCaller
import com.pgdevhouse.callerlens.data.formatLastCall
import com.pgdevhouse.callerlens.data.formatPhoneNumber
import com.pgdevhouse.callerlens.data.meaningfulCallerName
import com.pgdevhouse.callerlens.data.canLookUpRecentCaller
import com.pgdevhouse.callerlens.data.canMarkCallerSpam
import com.pgdevhouse.callerlens.data.isDirectoryNumber
import com.pgdevhouse.callerlens.data.isUsablePhoneNumber
import com.pgdevhouse.callerlens.data.normalizedPhoneKey
import com.pgdevhouse.callerlens.ui.theme.DialSpaceTheme
import com.pgdevhouse.callerlens.messaging.*
import androidx.compose.material.icons.filled.Message
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class HomeTab { RECENTS, CONTACTS, KEYPAD, MESSAGES, VOICEMAIL, SETTINGS, JOURNAL, ANALYTICS }

private const val RECENT_PREFS = "caller_lens_recent_callers"
private const val HIDDEN_PREFIX = "hidden_through_"
private const val SETTINGS_PREFS = "caller_lens_settings"
private const val KEEP_SCREEN_ON_KEY = "keep_screen_on_during_call"
private const val KEYPAD_SEARCH_KEY = "keypad_contact_search"

class MainActivity : ComponentActivity() {
    private var journalRequest by mutableStateOf(0)
    private var messageRequest by mutableStateOf(MessageRequest())
    private fun handleMessageIntent(intent: Intent?) {
        if (intent == null) return
        val scheme = intent.data?.scheme
        val sendTo = intent.action == Intent.ACTION_SENDTO && scheme in listOf("sms", "smsto", "mms", "mmsto")
        if (!sendTo && !intent.getBooleanExtra(OPEN_MESSAGES, false)) return
        // Open a draft only. Do not accept notification routing extras on a send-to link.
        val link = if (sendTo) composeLink(
            intent.data?.encodedSchemeSpecificPart.orEmpty(),
            intent.getStringExtra("sms_body") ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ) { android.net.Uri.decode(it) } else null
        messageRequest = MessageRequest(
            sequence = (messageRequest.sequence + 1).coerceAtLeast(1),
            address = link?.address.orEmpty(),
            body = link?.body.orEmpty(),
            thread = if (sendTo) -1 else intent.getLongExtra(MESSAGE_THREAD, -1),
            showSpam = !sendTo && intent.getBooleanExtra(OPEN_SPAM, false),
            compose = sendTo,
            recovery = !sendTo && intent.getBooleanExtra(OPEN_MMS_RECOVERY, false)
        )
    }
    private fun applySystemBars(dark: Boolean) {
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        window.statusBarColor = if (dark) 0xFF0A1424.toInt() else 0xFFF1F5FB.toInt()
        window.navigationBarColor = window.statusBarColor
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleMessageIntent(intent)
        if (intent.getBooleanExtra(JournalReminderReceiver.OPEN_JOURNAL, false)) journalRequest++
    }
    override fun onResume() {
        super.onResume()
        com.pgdevhouse.callerlens.messaging.DeferredNotifications.flush(this)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialNumber = intent?.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
        handleMessageIntent(intent)
        if (intent?.getBooleanExtra(JournalReminderReceiver.OPEN_JOURNAL, false) == true) journalRequest++

        val personalization = PersonalizationStore(this)
        setContent {
            val revision by PersonalizationStore.revision.collectAsState()
            val appearance = remember(revision) { personalization.appearance() }
            val dark = appearance.dark(isSystemInDarkTheme())
            SideEffect { applySystemBars(dark) }
            DialSpaceTheme(darkTheme = dark, appearance = appearance) {
                DialSpaceHome(initialNumber = initialNumber, journalRequest = journalRequest, incomingMessage = messageRequest, appearance = appearance, onAppearance = personalization::setAppearance)
            }
        }
    }
}

@Composable
private fun MainActivity.DialSpaceHome(initialNumber: String, journalRequest: Int, incomingMessage: MessageRequest, appearance: AppearanceSettings, onAppearance: (AppearanceSettings) -> Unit) {
    val context = this
    val repository = remember(context) { CallLogRepository(context) }
    val blockedRepository = remember(context) { BlockedNumberRepository(context) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val tabStateHolder = rememberSaveableStateHolder()

    var defaultDialer by remember { mutableStateOf(holdsDialerRole(context)) }
    var permissionsGranted by remember { mutableStateOf(requiredPermissions().all { hasPermission(context, it) }) }
    var recentCallers by remember { mutableStateOf<List<RecentCaller>>(emptyList()) }
    var dialNumber by rememberSaveable { mutableStateOf(initialNumber) }
    var selectedTab by rememberSaveable { mutableStateOf(if (initialNumber.isNotBlank()) HomeTab.KEYPAD else HomeTab.RECENTS) }
    val journalStore = remember { com.pgdevhouse.callerlens.data.JournalStore(context) }
    var journalEntry by remember { mutableStateOf<com.pgdevhouse.callerlens.data.JournalEntry?>(null) }
    var profileNumber by remember { mutableStateOf<String?>(null) }
    var lookupNumber by rememberSaveable { mutableStateOf<String?>(null) }
    var journalRevision by remember { mutableStateOf(0) }
    var recentQuery by rememberSaveable { mutableStateOf("") }
    var showProtection by rememberSaveable { mutableStateOf(false) }
    var composeRequest by remember { mutableStateOf(MessageRequest()) }
    var requestSequence by rememberSaveable { mutableStateOf(0) }
    val openText: (String) -> Unit = { number ->
        val destination = smsDestination(number)
        // Always open the fixed-recipient conversation screen. If SMS access
        // is unavailable, that screen explains setup instead of auto-opening
        // another app's New Message composer.
        if (destination != null) {
            requestSequence++
            composeRequest = MessageRequest(requestSequence, destination, openDirectConversation = true)
            selectedTab = HomeTab.MESSAGES
        }
    }
    LaunchedEffect(incomingMessage) {
        if (incomingMessage.sequence > 0) {
            showProtection = false
            requestSequence++
            composeRequest = incomingMessage.copy(sequence = requestSequence)
            selectedTab = HomeTab.MESSAGES
        }
    }
    LaunchedEffect(journalRequest) { if (journalRequest > 0) selectedTab = HomeTab.JOURNAL }
    LaunchedEffect(permissionsGranted) { JournalReminderReceiver.refresh(context) }
    val keypadPrefs = remember(context) { context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE) }
    var keypadSearchEnabled by remember { mutableStateOf(keypadPrefs.getBoolean(KEYPAD_SEARCH_KEY, false)) }
    var keypadContacts by remember { mutableStateOf(emptyList<PhoneContact>()) }
    var speedKey by remember { mutableStateOf<String?>(null) }
    val speedStore = remember { SpeedDialStore(context) }
    var speedRevision by remember { mutableStateOf(0) }
    var contactsRevision by remember { mutableStateOf(0) }
    var callLogGranted by remember { mutableStateOf(hasPermission(context, Manifest.permission.READ_CALL_LOG)) }
    var callHistory by remember { mutableStateOf<List<CallHistoryEntry>>(emptyList()) }
    var incomingInsights by rememberSaveable { mutableStateOf(false) }
    var fullScreenAllowed by remember { mutableStateOf(canUseFullScreenCalls(context)) }
    var detailCaller by remember { mutableStateOf<RecentCaller?>(null) }
    var detailStats by remember { mutableStateOf<NumberStats?>(null) }
    var showBlockedNumbers by remember { mutableStateOf(false) }
    var pendingSystemBlock by rememberSaveable { mutableStateOf<String?>(null) }
    val protectionRevision by com.pgdevhouse.callerlens.messaging.ProtectionStore.revision.collectAsState()
    val protectionStore = remember(context) { com.pgdevhouse.callerlens.messaging.ProtectionStore(context) }
    var blockedNumbers by remember { mutableStateOf<List<BlockedNumberItem>>(emptyList()) }
    var blockedNumbersLoading by remember { mutableStateOf(false) }
    var keepScreenOnDuringCall by remember {
        mutableStateOf(
            context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEEP_SCREEN_ON_KEY, false)
        )
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        defaultDialer = holdsDialerRole(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionsGranted = requiredPermissions().all { hasPermission(context, it) }
        callLogGranted = hasPermission(context, Manifest.permission.READ_CALL_LOG)
    }

    val fullScreenLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        fullScreenAllowed = canUseFullScreenCalls(context)
    }

    val callPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionsGranted = requiredPermissions().all { hasPermission(context, it) }
        Toast.makeText(context, if (granted) "Phone permission granted. Tap Call again." else "Phone permission is needed to place calls.", Toast.LENGTH_SHORT).show()
    }
    val callNumber: (String) -> Unit = { number ->
        if (hasPermission(context, Manifest.permission.CALL_PHONE)) placeCall(context, number)
        else callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
    }

    // Direct dialing does not load or match contacts. Speed-dial assignment
    // still needs the address book when explicitly opened.
    val needsKeypadContacts = selectedTab == HomeTab.KEYPAD && (keypadSearchEnabled || speedKey != null)
    LaunchedEffect(needsKeypadContacts, contactsRevision, permissionsGranted) {
        if (needsKeypadContacts && hasPermission(context,Manifest.permission.READ_CONTACTS)) {
            try { keypadContacts = ContactsRepository(context).contacts() } catch(e: CancellationException) { throw e } catch(_:Exception) { keypadContacts = emptyList() }
        } else keypadContacts = emptyList()
    }
    speedKey?.let { key -> SpeedDialDialog(key,speedStore,keypadContacts,{speedKey=null},{speedRevision++}) }
    val onLongDigit: (String) -> Unit = { digit ->
        when {
            digit == "0" && dialNumber.isEmpty() -> dialNumber = "+"
            digit == "1" && dialNumber.isEmpty() -> {
                if (hasPermission(context, Manifest.permission.CALL_PHONE)) {
                    val mailbox = context.getSharedPreferences("caller_lens_voicemail", Context.MODE_PRIVATE).getString("number", "").orEmpty()
                    dialVoicemail(context, mailbox)
                } else selectedTab = HomeTab.VOICEMAIL
            }
            digit in (2..9).map(Int::toString) && dialNumber.isEmpty() -> {
                val saved = speedStore.number(digit)
                if (saved != null) callNumber(saved) else speedKey = digit
            }
            else -> dialNumber += digit
        }
    }
    var callLogRevision by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(callLogGranted) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { callLogRevision++ }
        }
        if (callLogGranted) runCatching { context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer) }
        onDispose { runCatching { context.contentResolver.unregisterContentObserver(observer) } }
    }
    var outcomeName by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(callLogGranted, defaultDialer, callLogRevision) {
        if (callLogGranted) {
            recentCallers = repository.recentCallers().filterNot { isCallerHidden(context, it) }
            callHistory = repository.callHistory()
        } else {
            recentCallers = emptyList()
            callHistory = emptyList()
        }
        if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
            blockedNumbersLoading = true
            blockedNumbers = blockedRepository.blockedNumbers()
            blockedNumbersLoading = false
        } else {
            blockedNumbers = emptyList()
        }
    }

    // A call can finish while MainActivity is sitting behind CallActivity. Refresh on
    // every resume, then once more shortly afterward because some phone apps/providers
    // write the final call-log row a fraction of a second after Telecom disconnects.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                contactsRevision++
                journalRevision++
                JournalReminderReceiver.refresh(context)
                val nowPermissionsGranted = requiredPermissions().all { hasPermission(context, it) }
                permissionsGranted = nowPermissionsGranted
                callLogGranted = hasPermission(context, Manifest.permission.READ_CALL_LOG)
                defaultDialer = holdsDialerRole(context)
                fullScreenAllowed = canUseFullScreenCalls(context)

                scope.launch {
                    if (hasPermission(context, Manifest.permission.READ_CALL_LOG)) {
                        recentCallers = repository.recentCallers().filterNot { isCallerHidden(context, it) }
                        callHistory = repository.callHistory()
                        delay(700)
                        recentCallers = repository.recentCallers().filterNot { isCallerHidden(context, it) }
                        callHistory = repository.callHistory()
                    } else {
                        recentCallers = emptyList()
                        callHistory = emptyList()
                    }
                    blockedNumbers = if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                        blockedRepository.blockedNumbers()
                    } else {
                        emptyList()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = selectedTab == HomeTab.JOURNAL || selectedTab == HomeTab.ANALYTICS || selectedTab == HomeTab.VOICEMAIL) { selectedTab = HomeTab.RECENTS }
    journalEntry?.let { JournalEditor(it, { journalEntry = null }, { journalRevision++ }) }
    profileNumber?.let { CallerProfileEditor(it, { profileNumber = null }, { journalRevision++ }) }
    lookupNumber?.let { number ->
        if (callLogGranted) RecentCallerLookupDialog(number, { lookupNumber = null }, { journalRevision++; lookupNumber = null })
    }
    LaunchedEffect(callLogGranted) { if (!callLogGranted) lookupNumber = null }
    BackHandler(enabled = showProtection) { showProtection = false }
    if (showProtection) {
        ProtectionCenter(
            blockedCalls = if (callLogGranted) callHistory.count { it.type == CallLog.Calls.BLOCKED_TYPE } else null,
            onClose = { showProtection = false; journalRevision++ },
            onSpam = {
                showProtection = false
                requestSequence++
                composeRequest = MessageRequest(sequence = requestSequence, showSpam = true)
                selectedTab = HomeTab.MESSAGES
            }
        )
        return
    }
    BackHandler(enabled = showBlockedNumbers) { showBlockedNumbers = false }

    if (showBlockedNumbers) {
        BlockedNumbersScreen(
            blockedNumbers = blockedNumbers,
            loading = blockedNumbersLoading,
            canManage = BlockedNumberContract.canCurrentUserBlockNumbers(context),
            onBack = { showBlockedNumbers = false },
            onUnblock = { item ->
                scope.launch {
                    val unblocked = blockedRepository.unblock(item)
                    if (unblocked) {
                        blockedNumbers = blockedRepository.blockedNumbers()
                        Toast.makeText(context, "Number unblocked.", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "DialSpace could not unblock this number.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
        return
    }

    pendingSystemBlock?.let { number ->
        AlertDialog(onDismissRequest = { pendingSystemBlock = null }, title = { Text("Block calls and messages?") },
            text = { Text("Android may discard future calls and texts from $number before DialSpace receives them. Existing history is unchanged.") },
            confirmButton = { TextButton(onClick = {
                pendingSystemBlock = null
                if (blockNumber(context, number)) scope.launch { blockedNumbers = blockedRepository.blockedNumbers() }
            }) { Text("Block number", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { pendingSystemBlock = null }) { Text("Cancel") } })
    }
    detailCaller?.let { caller ->
        CallerDetailsDialog(
            caller = caller,
            stats = detailStats,
            onDismiss = {
                detailCaller = null
                detailStats = null
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                HomeTab.entries.filter { it != HomeTab.JOURNAL && it != HomeTab.ANALYTICS && it != HomeTab.VOICEMAIL }.forEach { tab ->
                    val (label, icon) = when (tab) {
                        HomeTab.RECENTS -> "Recents" to Icons.Default.History
                        HomeTab.CONTACTS -> "Contacts" to Icons.Default.Contacts
                        HomeTab.KEYPAD -> "Keypad" to Icons.Default.Dialpad
                        HomeTab.MESSAGES -> "Messages" to Icons.Default.Message
                        HomeTab.VOICEMAIL -> "Voicemail" to Icons.Default.Voicemail
                        HomeTab.SETTINGS -> "Settings" to Icons.Default.Settings
                        HomeTab.JOURNAL, HomeTab.ANALYTICS -> "Recents" to Icons.Default.History
                    }
                    NavigationBarItem(selected = selectedTab == tab || (tab == HomeTab.RECENTS && selectedTab in listOf(HomeTab.JOURNAL, HomeTab.ANALYTICS)), onClick = { selectedTab = tab },
                        icon = { Icon(icon, null) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurface,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface))
                }
            }
        }
    ) { padding ->
        tabStateHolder.SaveableStateProvider(selectedTab.name) {
            if (selectedTab == HomeTab.JOURNAL) {
                JournalScreen(Modifier.padding(padding), onBack = { selectedTab = HomeTab.RECENTS }, onCall = callNumber)
            } else if (selectedTab == HomeTab.ANALYTICS) {
                AnalyticsScreen(Modifier.padding(padding), contactsRevision, onBack = { selectedTab = HomeTab.RECENTS }, onCall = callNumber)
            } else if (selectedTab == HomeTab.CONTACTS) {
                ContactsScreen(Modifier.padding(padding), onCall = callNumber, onText = openText)
            } else if (selectedTab == HomeTab.MESSAGES) {
                MessagesScreen(Modifier.padding(padding), request = composeRequest, onCall = callNumber, onProtection = { showProtection = true })
            } else if (selectedTab == HomeTab.VOICEMAIL) {
                VoicemailScreen(Modifier.padding(padding))
            } else if (selectedTab == HomeTab.SETTINGS) {
                DialSpaceSettings(
                    modifier = Modifier.padding(padding), appearance = appearance, onAppearance = onAppearance,
                    defaultDialer = defaultDialer, permissionsGranted = permissionsGranted, fullScreenAllowed = fullScreenAllowed,
                    keepScreenOn = keepScreenOnDuringCall, onKeepScreenOn = { enabled ->
                        keepScreenOnDuringCall = enabled
                        keypadPrefs.edit().putBoolean(KEEP_SCREEN_ON_KEY, enabled).apply()
                    },
                    keypadSearch = keypadSearchEnabled, onKeypadSearch = { enabled ->
                        keypadSearchEnabled = enabled
                        keypadPrefs.edit().putBoolean(KEYPAD_SEARCH_KEY, enabled).apply()
                    },
                    onDefaultPhone = {
                        val roleManager = context.getSystemService(RoleManager::class.java)
                        if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) && !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
                            runCatching {
                                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                            }.onFailure {
                                Toast.makeText(context, "Couldn't open the Android Phone role chooser.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }, onPermissions = { permissionLauncher.launch(requiredPermissions()) },
                    onFullScreen = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) fullScreenLauncher.launch(
                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply { data = Uri.parse("package:${context.packageName}") })
                    },
                    onVoicemail = { selectedTab = HomeTab.VOICEMAIL },
                    onMessages = { selectedTab = HomeTab.MESSAGES },
                    onProtection = { showProtection = true }
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 18.dp,
                        end = 18.dp,
                        top = 20.dp,
                        bottom = 30.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        BrandHeader(defaultDialer = defaultDialer)
                    }

                    if ((selectedTab == HomeTab.SETTINGS || selectedTab == HomeTab.RECENTS) && (!defaultDialer || !permissionsGranted || !fullScreenAllowed)) {
                        item {
                            SectionHeader(
                                title = "Finish setup",
                                subtitle = "DialSpace works best with all phone permissions enabled"
                            )
                        }
                    }

                    if ((selectedTab == HomeTab.SETTINGS || selectedTab == HomeTab.RECENTS) && !defaultDialer) {
                        item {
                            SetupCard(
                                title = "Default phone app",
                                body = "Make DialSpace your Phone app so Android routes incoming and active calls through it.",
                                button = "Set DialSpace as default",
                                onClick = {
                                    val roleManager = context.getSystemService(RoleManager::class.java)
                                    if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                                        roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                                    }
                                }
                            )
                        }
                    }

                    if ((selectedTab == HomeTab.SETTINGS || selectedTab == HomeTab.RECENTS) && !permissionsGranted) {
                        item {
                            SetupCard(
                                title = "Call history & contacts",
                                body = "These permissions let DialSpace show caller names, frequency, and previous call outcomes.",
                                button = "Grant permissions",
                                onClick = { permissionLauncher.launch(requiredPermissions()) }
                            )
                        }
                    }

                    if ((selectedTab == HomeTab.SETTINGS || selectedTab == HomeTab.RECENTS) && !fullScreenAllowed) {
                        item {
                            SetupCard(
                                title = "Incoming-call display",
                                body = "Allow full-screen incoming calls so DialSpace can appear over the lock screen when Android permits it.",
                                button = "Open full-screen call setting",
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                        fullScreenLauncher.launch(
                                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                                data = Uri.parse("package:${context.packageName}")
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    }

                    if (selectedTab == HomeTab.KEYPAD) item {
                        SectionHeader(
                            title = "Dialer",
                            subtitle = "Place a call without leaving DialSpace"
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Search contacts", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                                Text(
                                    if (keypadSearchEnabled) "Match names and numbers as you type" else "Direct dialing · no automatic search",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = keypadSearchEnabled,
                                onCheckedChange = { enabled ->
                                    keypadSearchEnabled = enabled
                                    keypadPrefs.edit().putBoolean(KEYPAD_SEARCH_KEY, enabled).apply()
                                },
                                modifier = Modifier.semantics { contentDescription = "Search contacts" }
                            )
                        }
                        DialerCard(
                            number = dialNumber,
                            onNumberChange = { dialNumber = it.filter { ch -> ch.isDigit() || ch in "+*#" } },
                            onDigit = { dialNumber += it },
                            onBackspace = { if (dialNumber.isNotEmpty()) dialNumber = dialNumber.dropLast(1) },
                            onClearNumber = { dialNumber = "" },
                            onCall = { callNumber(dialNumber) },
                            onLongDigit = onLongDigit
                        )
                        if (keypadSearchEnabled && dialNumber.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            DialSuggestions(dialNumber, keypadContacts) { dialNumber = it }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Speed dial · hold 2–9 on an empty keypad", color = MaterialTheme.colorScheme.onBackground)
                        val assigned = remember(speedRevision) { (2..9).map { it.toString() }.associateWith { speedStore.name(it) } }
                        (2..9).chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { n -> OutlinedButton(onClick={ speedKey=n.toString() },modifier=Modifier.weight(1f)) { Text("$n · ${assigned[n.toString()] ?: "Assign"}",maxLines=1,overflow=TextOverflow.Ellipsis) } }
                            }
                        }
                        if (dialNumber.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            if (smsDestination(dialNumber) != null) OutlinedButton(onClick = { openText(dialNumber) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Message, null); Text("  Text this number")
                            }
                            Button(onClick = { openContactIntent(context, Intent(Intent.ACTION_INSERT).setType(ContactsContract.Contacts.CONTENT_TYPE)
                                .putExtra(ContactsContract.Intents.Insert.PHONE, dialNumber)) }) {
                                Icon(Icons.Default.PersonAdd, null)
                                Text(" Add to contacts")
                            }
                            if (isDirectoryNumber(dialNumber)) {
                                PublicNumberSearch(dialNumber)
                                TextButton(onClick = { profileNumber = dialNumber }) { Text("Remember caller name") }
                            }
                        }
                    }

                    if (selectedTab == HomeTab.RECENTS) {
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { selectedTab = HomeTab.JOURNAL }, modifier = Modifier.weight(1f)) { Text("Call Journal") }
                                OutlinedButton(onClick = { selectedTab = HomeTab.ANALYTICS }, modifier = Modifier.weight(1f)) { Text("Analytics") }
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !incomingInsights, onClick = { incomingInsights = false }, label = { Text("All calls") }, colors = contactChipColors())
                                FilterChip(selected = incomingInsights, onClick = { incomingInsights = true }, label = { Text("Caller insights") }, colors = contactChipColors())
                            }
                        }
                        if (!incomingInsights) {
                            item { SectionHeader("Recent calls", "Up to 300 calls from the last 30 days, newest first") }
                            item { OutlinedTextField(recentQuery, { recentQuery = it }, label = { Text("Search recent calls") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                            item {
                                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item { FilterChip(selected = outcomeName.isEmpty(), onClick = { outcomeName = "" }, label = { Text("All") }, colors = contactChipColors()) }
                                    items(com.pgdevhouse.callerlens.data.CallOutcome.entries.filter { it.filterable }, key = { it.name }) { option ->
                                        FilterChip(selected = outcomeName == option.name, onClick = { outcomeName = option.name }, label = { Text(option.label) }, colors = contactChipColors())
                                    }
                                }
                            }
                            if (!callLogGranted) {
                                item { EmptyStateCard("Call history permission needed", "Grant call-log access in Settings to see recent calls.") }
                            } else if (callHistory.isEmpty()) {
                                item { EmptyStateCard("No recent calls", "Your call history will appear here.") }
                            } else {
                                val filtered = callHistory.filter { (outcomeName.isEmpty() || com.pgdevhouse.callerlens.data.CallOutcome.of(it.type).name == outcomeName) && (recentQuery.isBlank() || (isUsablePhoneNumber(it.number, it.presentation) && (it.name.orEmpty().contains(recentQuery.trim(), true) || journalStore.profile(it.number).identityName.contains(recentQuery.trim(), true) || it.number.contains(recentQuery.trim(), true)))) }
                                if (filtered.isEmpty()) item { EmptyStateCard("No matching calls", "Try another name, number or filter.") }
                                filtered.groupBy { callDayLabel(it.date) }.forEach { (day, dayCalls) ->
                                item(key = "day-$day") { Text(day, style = MaterialTheme.typography.titleSmall) }
                                items(dayCalls, key = { it.id }) { entry ->
                                    val saved = remember(entry.id, entry.date, journalRevision) { journalStore.entryFor(entry) }
                                    val remembered = remember(entry.number, entry.presentation, journalRevision) { if (isUsablePhoneNumber(entry.number, entry.presentation)) journalStore.profile(entry.number).identityName else "" }
                                    val allowed = isUsablePhoneNumber(entry.number, entry.presentation)
                                    val markedSpam = remember(entry.number, allowed, journalRevision, protectionRevision) {
                                        allowed && protectionStore.callMarkedSpam(entry.number)
                                    }
                                    val needsContactLookup = allowed && isDirectoryNumber(entry.number) && meaningfulCallerName(entry.name, entry.number) == null && hasPermission(context, Manifest.permission.READ_CONTACTS)
                                    val directoryRevision by com.pgdevhouse.callerlens.data.DeepLookupStore.revision.collectAsState()
                                    var directoryName by remember(entry.number, allowed, journalRevision, directoryRevision) { mutableStateOf<String?>(null) }
                                    LaunchedEffect(entry.number, allowed, journalRevision, directoryRevision) {
                                        if (allowed && isDirectoryNumber(entry.number)) directoryName = com.pgdevhouse.callerlens.data.DeepLookupStore.find(context, entry.number, includeDetails = false)?.businessName
                                    }
                                    var contactName by remember(entry.number, entry.presentation, contactsRevision, needsContactLookup) { mutableStateOf<String?>(null) }
                                    LaunchedEffect(entry.number, entry.presentation, contactsRevision, needsContactLookup) {
                                        if (needsContactLookup) contactName = localContactName(context, entry.number)
                                    }
                                    CallHistoryCard(entry, rememberedName = remembered, contactName = contactName, directoryName = directoryName, hasNote = saved != null, markedSpam = markedSpam, onToggleSpam = {
                                        if (allowed && protectionStore.setSpam(entry.number, !markedSpam)) {
                                            journalRevision++
                                            Toast.makeText(context, if (markedSpam) "Spam label removed" else "Marked as spam · calls warn; direct messages go to Spam", Toast.LENGTH_SHORT).show()
                                        } else Toast.makeText(context, "Could not update spam label", Toast.LENGTH_SHORT).show()
                                    }, onLookup = { lookupNumber = entry.number }, onJournal = { journalEntry = journalStore.fromCall(entry.copy(name = contactName ?: meaningfulCallerName(entry.name, entry.number) ?: remembered)) }, onProfile = { profileNumber = entry.number }, onCall = { callNumber(entry.number) }, onText = { openText(entry.number) }, onAdd = {
                                        openContactIntent(context, Intent(Intent.ACTION_INSERT).setType(ContactsContract.Contacts.CONTENT_TYPE)
                                            .putExtra(ContactsContract.Intents.Insert.PHONE, entry.number))
                                    })
                                }
                                }
                            }
                        } else {
                            item {
                                SectionHeader(
                                    title = "Recent incoming callers",
                                    subtitle = if (recentCallers.isEmpty()) {
                                        "Your repeat callers will appear here"
                                    } else {
                                        "${recentCallers.size} caller${if (recentCallers.size == 1) "" else "s"} • Swipe to remove • Long-press for options"
                                    }
                                )
                            }

                            if (!callLogGranted) {
                                item {
                                    EmptyStateCard(
                                        title = "Call history permission needed",
                                        body = "Grant call-log access to see repeat callers and call frequency."
                                    )
                                }
                            } else if (recentCallers.isEmpty()) {
                                item {
                                    EmptyStateCard(
                                        title = "No recent incoming callers",
                                        body = "DialSpace will group incoming calls from the last 30 days here."
                                    )
                                }
                            } else {
                                items(recentCallers, key = { recentCallerKey(it.number) }) { caller ->
                                    RecentCallerCard(
                                        caller = caller,
                                        onCall = { callNumber(caller.number) },
                                        onText = { openText(caller.number) },
                                        onDetails = {
                                            detailCaller = caller
                                            detailStats = null
                                            scope.launch {
                                                detailStats = repository.statsFor(caller.number, 30)
                                            }
                                        },
                                        onAddToContacts = { addToContacts(context, caller) },
                                        onBlock = { pendingSystemBlock = caller.number },
                                        onRemove = {
                                            hideCallerUntilNextCall(context, caller)
                                            recentCallers = recentCallers.filterNot {
                                                recentCallerKey(it.number) == recentCallerKey(caller.number)
                                            }
                                            Toast.makeText(
                                                context,
                                                "Removed from caller insights. It will return if this number calls again.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    )
                                }
                            }
                        } // Caller insights
                    } // Recents
                }
            } // non-contacts tab
        } // tab state provider
    }
}

@Composable
private fun CallHistoryCard(entry: CallHistoryEntry, rememberedName: String, contactName: String?, directoryName: String?, hasNote: Boolean, markedSpam: Boolean, onToggleSpam: () -> Unit, onLookup: () -> Unit, onJournal: () -> Unit, onProfile: () -> Unit, onCall: () -> Unit, onText: () -> Unit, onAdd: () -> Unit) {
    val outcome = com.pgdevhouse.callerlens.data.CallOutcome.of(entry.type)
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    val callable = entry.presentation == android.telecom.TelecomManager.PRESENTATION_ALLOWED && isUsablePhoneNumber(entry.number)
    val logName = meaningfulCallerName(entry.name, entry.number)
    val personalName = meaningfulCallerName(rememberedName, entry.number)
    val shownName = contactName ?: logName ?: personalName ?: directoryName
    val canLookup = canLookUpRecentCaller(entry.number, callable)
    Card(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CallOutcomeIcon(outcome)
            Column(Modifier.weight(1f)) {
                Text(if (callable) shownName ?: formatPhoneNumber(entry.number) else fallbackCallerName(entry.presentation), style = MaterialTheme.typography.titleMedium)
                if (callable && shownName != null) Text(formatPhoneNumber(entry.number) + if (logName == null && contactName == null) { if (personalName != null) " · Name you saved" else " · © OpenStreetMap contributors (unverified)" } else "", style = MaterialTheme.typography.bodySmall)
                if (markedSpam) Text("Marked as spam by you", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                Text("${outcome.label} • ${formatLastCall(entry.date)}${if (entry.duration > 0) " • ${durationLabel(entry.duration)}" else ""}", style = MaterialTheme.typography.bodySmall,
                    color = outcomeColor(outcome))
            }
            if (callable && logName == null && contactName == null) IconButton(onClick = onAdd) { Icon(Icons.Default.PersonAdd, "Add number to contacts") }
            if (callable && smsDestination(entry.number) != null) FilledTonalIconButton(onClick = onText) { Icon(Icons.Default.Message, "Text this number") }
            IconButton(onClick = onCall, enabled = callable) { Icon(Icons.Default.Call, "Call back") }
        }
        if (expanded && callable) Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val actionPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
            TextButton(onClick = onJournal, modifier = Modifier.weight(1f), contentPadding = actionPadding) {
                Text(if (hasNote) "Edit journal" else "Add to journal", textAlign = TextAlign.Center)
            }
            TextButton(onClick = onProfile, modifier = Modifier.weight(1f), contentPadding = actionPadding) {
                Text("Caller profile", textAlign = TextAlign.Center)
            }
            if (canMarkCallerSpam(entry.number, callable)) {
                TextButton(onClick = onToggleSpam, modifier = Modifier.weight(1f), contentPadding = actionPadding,
                    colors = ButtonDefaults.textButtonColors(contentColor = if (markedSpam) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)) {
                    Text(if (markedSpam) "Remove spam" else "Mark as spam", textAlign = TextAlign.Center)
                }
            }
        }
        if (expanded && canLookup) {
            OutlinedButton(onClick = onLookup, modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Look up caller")
            }
        }
        }
    }
}

@Composable
private fun BrandHeader(defaultDialer: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            modifier = Modifier.size(58.dp),
            shape = CircleShape,
            color = Color(0xFF0A1450),
            shadowElevation = 6.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null, modifier = Modifier.size(58.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                androidx.compose.ui.res.stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                androidx.compose.ui.res.stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.82f)
            )
        }

        if (defaultDialer) {
            StatusBadge("DEFAULT")
        }
    }
}

@Composable
private fun StatusBadge(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.74f)
        )
    }
}

@Composable
private fun PreferenceCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Keep screen on during calls",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    if (checked) "Display stays awake while DialSpace is handling a call" else "Android may turn the display off normally",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.72f)
                )
            }

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.background,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.background,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    }
}

@Composable
private fun BlockedNumbersEntryCard(
    count: Int,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Block, contentDescription = null)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text("Blocked numbers", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (count == 1) "1 number currently blocked" else "$count numbers currently blocked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }

            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.background.copy(alpha = 0.45f))
            ) {
                Text("Manage")
            }
        }
    }
}

@Composable
private fun BlockedNumbersScreen(
    blockedNumbers: List<BlockedNumberItem>,
    loading: Boolean,
    canManage: Boolean,
    onBack: () -> Unit,
    onUnblock: (BlockedNumberItem) -> Unit
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 18.dp,
                bottom = 30.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(46.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Blocked numbers",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            "Numbers blocked through Android's phone system",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.74f)
                        )
                    }
                }
            }

            when {
                !canManage -> item {
                    EmptyStateCard(
                        title = "Blocked list unavailable",
                        body = "DialSpace must be the default Phone app to manage Android's blocked numbers."
                    )
                }
                loading -> item {
                    EmptyStateCard(
                        title = "Loading blocked numbers…",
                        body = "DialSpace is checking Android's blocked-number list."
                    )
                }
                blockedNumbers.isEmpty() -> item {
                    EmptyStateCard(
                        title = "No blocked numbers",
                        body = "Numbers you block in DialSpace will appear here so you can unblock them later."
                    )
                }
                else -> items(blockedNumbers, key = { it.id }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(44.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Block, contentDescription = null)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    formatPhoneNumber(item.number),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "Blocked",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                )
                            }
                            Button(
                                onClick = { onUnblock(item) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Unblock")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialerCard(
    number: String,
    onNumberChange: (String) -> Unit,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearNumber: () -> Unit,
    onCall: () -> Unit,
    onLongDigit: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = number,
                onValueChange = onNumberChange,
                placeholder = { Text("Enter a phone number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp
                ),
                shape = RoundedCornerShape(18.dp),
                trailingIcon = {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                enabled = number.isNotEmpty(),
                                role = Role.Button,
                                onClickLabel = "Delete last digit",
                                onLongClickLabel = "Clear entire number",
                                onClick = onBackspace,
                                onLongClick = onClearNumber
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Backspace,
                            contentDescription = "Delete digit",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (number.isNotEmpty()) 1f else 0.38f
                            )
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    focusedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    cursorColor = MaterialTheme.colorScheme.primary
                )
            )

            DialPad(
                onDigit = onDigit,
                onCall = onCall,
                callEnabled = number.isNotBlank(),
                onLongDigit = onLongDigit
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialPad(onDigit: (String) -> Unit, onCall: () -> Unit, callEnabled: Boolean, onLongDigit: (String) -> Unit) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("*", "0", "#")
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { digit ->
                    Surface(
                        modifier = Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(18.dp))
                            .combinedClickable(onClickLabel = "Enter $digit", onLongClickLabel = if (digit == "1") "Voicemail" else if (digit == "0") "Plus" else "Speed dial $digit", onClick = { onDigit(digit) }, onLongClick = { onLongDigit(digit) }),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(digit, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(DialSearch.letters[digit.first()] ?: when(digit) { "1" -> "Voicemail"; "0" -> "+"; else -> " " }, style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        Button(
            onClick = onCall,
            enabled = callEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        ) {
            Icon(Icons.Default.Call, contentDescription = null)
            Text("  CALL", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SetupCard(title: String, body: String, button: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
            )
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(button)
            }
        }
    }
}

@Composable
private fun EmptyStateCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.72f)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCallerCard(
    caller: RecentCaller,
    onCall: () -> Unit,
    onText: () -> Unit,
    onDetails: () -> Unit,
    onAddToContacts: () -> Unit,
    onBlock: () -> Unit,
    onRemove: () -> Unit
) {
    var menuOpen by remember(caller.number) { mutableStateOf(false) }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) {
                onRemove()
                true
            } else {
                true
            }
        }
    )

    if (menuOpen) {
        CallerActionsDialog(
            caller = caller,
            canManageNumber = isUsablePhoneNumber(caller.number),
            onDismiss = { menuOpen = false },
            onDetails = {
                menuOpen = false
                onDetails()
            },
            onCall = {
                menuOpen = false
                onCall()
            },
            onAddToContacts = {
                menuOpen = false
                onAddToContacts()
            },
            onBlock = {
                menuOpen = false
                onBlock()
            },
            onRemove = {
                menuOpen = false
                onRemove()
            }
        )
    }

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Remove from caller insights",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {},
                    onLongClick = { menuOpen = true }
                ),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                CallerInitialAvatar(caller)

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = caller.cachedName?.takeIf { it.isNotBlank() }
                            ?: formatPhoneNumber(caller.number),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!caller.cachedName.isNullOrBlank()) {
                        Text(
                            formatPhoneNumber(caller.number),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f)
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        SmallPill("${caller.count} calls")
                        SmallPill(recentTypeLabel(caller.lastType))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Last call ${formatLastCall(caller.lastCallMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (isUsablePhoneNumber(caller.number) && smsDestination(caller.number) != null) {
                        FilledTonalIconButton(onClick = onText) { Icon(Icons.Default.Message, "Text this number") }
                    }
                    Surface(
                        modifier = Modifier.size(46.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground
                    ) {
                        IconButton(onClick = onCall) {
                            Icon(Icons.Default.Call, contentDescription = "Call back")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallerInitialAvatar(caller: RecentCaller) {
    val label = caller.cachedName
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.first()
        ?.uppercaseChar()
        ?.toString()
        ?: "?"

    Surface(
        modifier = Modifier.size(52.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun SmallPill(text: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun CallerActionsDialog(
    caller: RecentCaller,
    canManageNumber: Boolean,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onCall: () -> Unit,
    onAddToContacts: () -> Unit,
    onBlock: () -> Unit,
    onRemove: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    caller.cachedName?.takeIf { it.isNotBlank() }
                        ?: formatPhoneNumber(caller.number),
                    style = MaterialTheme.typography.titleLarge
                )
                if (!caller.cachedName.isNullOrBlank()) {
                    Text(
                        formatPhoneNumber(caller.number),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PopupAction(Icons.Default.Info, "Details", onDetails)
                if (canManageNumber) {
                    PopupAction(Icons.Default.Call, "Call back", onCall)
                    PopupAction(Icons.Default.PersonAdd, "Add to contacts", onAddToContacts)
                    PopupAction(Icons.Default.Block, "Block number", onBlock)
                }
                PopupAction(Icons.Default.DeleteOutline, "Remove from recent callers", onRemove)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("Close", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun PopupAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CallerDetailsDialog(
    caller: RecentCaller,
    stats: NumberStats?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                caller.cachedName?.takeIf { it.isNotBlank() } ?: "Caller details",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    formatPhoneNumber(caller.number),
                    style = MaterialTheme.typography.titleMedium
                )
                if (stats == null) {
                    Text("Loading call details…")
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "${stats.total} calls in the last ${stats.days} days",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Last call: ${formatLastCall(stats.lastCallMillis ?: caller.lastCallMillis)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                DetailStat(stats.missed, "Missed")
                                DetailStat(stats.rejected, "Rejected")
                                DetailStat(stats.answered, "Answered")
                            }
                            if (stats.blocked > 0) {
                                Text(
                                    "${stats.blocked} blocked",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("Close", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun DetailStat(value: Int, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

private fun recentTypeLabel(type: Int): String = when (type) {
    CallLog.Calls.MISSED_TYPE -> "Missed"
    CallLog.Calls.REJECTED_TYPE -> "Rejected"
    CallLog.Calls.BLOCKED_TYPE -> "Blocked"
    CallLog.Calls.INCOMING_TYPE -> "Answered"
    else -> "Incoming"
}

private fun holdsDialerRole(context: Context): Boolean {
    val roleManager = context.getSystemService(RoleManager::class.java)
    return roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) && roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
}

private fun canUseFullScreenCalls(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
    return context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
}

private fun requiredPermissions(): Array<String> = buildList {
    add(Manifest.permission.READ_CALL_LOG)
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.CALL_PHONE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

internal fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun placeCall(context: Context, number: String) {
    if (number.isBlank()) return
    if (!hasPermission(context, Manifest.permission.CALL_PHONE)) return
    val telecom = context.getSystemService(TelecomManager::class.java)
    telecom.placeCall(Uri.fromParts("tel", number, null), Bundle.EMPTY)
}

private fun addToContacts(context: Context, caller: RecentCaller) {
    if (!isUsablePhoneNumber(caller.number)) {
        Toast.makeText(context, "This caller did not provide a usable phone number.", Toast.LENGTH_SHORT).show()
        return
    }

    val intent = Intent(Intent.ACTION_INSERT).apply {
        type = ContactsContract.Contacts.CONTENT_TYPE
        putExtra(ContactsContract.Intents.Insert.PHONE, caller.number)
        caller.cachedName?.takeIf { it.isNotBlank() }?.let {
            putExtra(ContactsContract.Intents.Insert.NAME, it)
        }
    }

    openContactIntent(context, intent)
}

private fun blockNumber(context: Context, number: String): Boolean {
    val blocked = BlockedNumberRepository.blockNow(context, number)
    Toast.makeText(context, if (blocked) "Number blocked by Android" else "Could not block this number. Check default app access and number.", Toast.LENGTH_LONG).show()
    return blocked
}

private fun hideCallerUntilNextCall(context: Context, caller: RecentCaller) {
    context.getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putLong(HIDDEN_PREFIX + recentCallerKey(caller.number), caller.lastCallMillis)
        .apply()
}

private fun isCallerHidden(context: Context, caller: RecentCaller): Boolean {
    val hiddenThrough = context.getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
        .getLong(HIDDEN_PREFIX + recentCallerKey(caller.number), Long.MIN_VALUE)
    return hiddenThrough >= caller.lastCallMillis
}

private fun recentCallerKey(number: String): String =
    normalizedPhoneKey(number) ?: number.trim().lowercase()

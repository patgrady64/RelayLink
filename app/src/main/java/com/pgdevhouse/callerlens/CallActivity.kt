package com.pgdevhouse.callerlens

import android.os.Bundle
import android.app.KeyguardManager
import androidx.compose.foundation.layout.safeDrawingPadding
import com.pgdevhouse.callerlens.data.CallerContext
import com.pgdevhouse.callerlens.data.CallerProfile
import com.pgdevhouse.callerlens.data.JournalStore
import com.pgdevhouse.callerlens.data.callerContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import android.telecom.Call
import android.telecom.Connection
import com.pgdevhouse.callerlens.data.resolveCallerIdentity
import com.pgdevhouse.callerlens.data.CallerIdentity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import com.pgdevhouse.callerlens.data.PersonalizationStore
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pgdevhouse.callerlens.data.CallLogRepository
import com.pgdevhouse.callerlens.data.NumberStats
import com.pgdevhouse.callerlens.data.fallbackCallerName
import com.pgdevhouse.callerlens.data.formatLastCall
import com.pgdevhouse.callerlens.data.formatPresentedPhoneNumber
import com.pgdevhouse.callerlens.data.isUsablePhoneNumber
import com.pgdevhouse.callerlens.telecom.CallSession
import com.pgdevhouse.callerlens.telecom.CallUiState
import com.pgdevhouse.callerlens.ui.theme.RelayLinkTheme

private const val SETTINGS_PREFS = "caller_lens_settings"
private const val KEEP_SCREEN_ON_KEY = "keep_screen_on_during_call"

class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Do not expose personal journal content in task snapshots or screenshots.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        applyKeepScreenOn(
            getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
                .getBoolean(KEEP_SCREEN_ON_KEY, false)
        )

        setContent {
            val revision by PersonalizationStore.revision.collectAsState()
            val appearance = remember(revision) { PersonalizationStore(this@CallActivity).appearance() }
            val dark = appearance.dark(isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                window.statusBarColor = if (dark) 0xFF0A1424.toInt() else 0xFFF1F5FB.toInt()
                window.navigationBarColor = window.statusBarColor
            }
            RelayLinkTheme(darkTheme = dark, appearance = appearance) {
                val state by CallSession.uiState.collectAsState()
                LaunchedEffect(state.hasCall) {
                    if (!state.hasCall) finishAndRemoveTask()
                }
                CallScreen(state)
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun applyKeepScreenOn(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun saveKeepScreenOn(enabled: Boolean) {
        getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(KEEP_SCREEN_ON_KEY, enabled)
            .apply()
        applyKeepScreenOn(enabled)
    }

    @Composable
    private fun CallScreen(state: CallUiState) {
        var stats by remember(state.number, state.numberPresentation) { mutableStateOf(NumberStats(days = 7)) }
        var statsLoaded by remember(state.number, state.numberPresentation) { mutableStateOf(false) }
        var keepScreenOn by remember {
            mutableStateOf(
                getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
                    .getBoolean(KEEP_SCREEN_ON_KEY, false)
            )
        }
        val hasUsableNumber = isUsablePhoneNumber(state.number, state.numberPresentation)

        var intelligence by remember(state.number, state.numberPresentation) { mutableStateOf<CallerContext?>(null) }
        var profile by remember(state.number, state.numberPresentation) { mutableStateOf(CallerProfile()) }
        var localName by remember(state.number, state.numberPresentation) { mutableStateOf<String?>(null) }
        LaunchedEffect(state.number, state.numberPresentation) {
            if (hasUsableNumber) localName = localContactName(this@CallActivity, state.number)
        }
        var deepResult by remember(state.number, state.numberPresentation, state.isConference) { mutableStateOf<com.pgdevhouse.callerlens.data.DeepResult?>(null) }
        LaunchedEffect(state.number, state.numberPresentation, state.isConference) {
            if (hasUsableNumber && !state.isConference) deepResult = com.pgdevhouse.callerlens.data.DeepLookupStore.find(this@CallActivity, state.number, includeDetails = false)
        }
        val identity = resolveCallerIdentity(state.number, hasUsableNumber && !state.isConference, localName ?: state.contactName, profile.identityName, state.networkName, deepResult?.businessName)
        var latestNote by remember(state.number, state.numberPresentation) { mutableStateOf<String?>(null) }
        var unlocked by remember { mutableStateOf(!getSystemService(KeyguardManager::class.java).isKeyguardLocked) }
        val ringing = state.state == Call.STATE_RINGING || state.state == Call.STATE_SIMULATED_RINGING
        val markedSpam = remember(state.number, state.numberPresentation, state.isConference, ringing) {
            hasUsableNumber && !state.isConference && com.pgdevhouse.callerlens.messaging.ProtectionStore(this@CallActivity).callMarkedSpam(state.number)
        }
        LaunchedEffect(Unit) {
            while (true) { unlocked = !getSystemService(KeyguardManager::class.java).isKeyguardLocked; delay(250) }
        }
        LaunchedEffect(state.number, state.numberPresentation, ringing) {
            statsLoaded = false
            intelligence = null
            if (hasUsableNumber) {
                try {
                    val journal = JournalStore(this@CallActivity)
                    profile = journal.profile(state.number)
                    latestNote = journal.latestNote(state.number)
                    val repository = CallLogRepository(this@CallActivity)
                    val rows = repository.insightHistory(number = state.number)
                    intelligence = rows?.let { callerContext(it, System.currentTimeMillis()) }
                    stats = intelligence?.let { NumberStats(it.week, it.missed, it.rejected, it.answered, it.blocked, it.last, 7) } ?: NumberStats(days = 7)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { intelligence = null }
            }
            statsLoaded = true
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                DecorativeBackdrop()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .then(if (!ringing) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (ringing) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                            CallScreenHeader(state)
                            Spacer(Modifier.height(10.dp))
                            CallerIdentity(state, identity)
                            deepResult?.let { result ->
                                val reports = listOfNotNull(result.ftc?.let { "FTC: ${it.count}" }, result.fcc?.let { "FCC: ${it.count}" })
                                if (reports.isNotEmpty()) Text("Public complaints · ${reports.joinToString(" · ")} (unverified)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                if (identity?.source == com.pgdevhouse.callerlens.data.IdentitySource.DIRECTORY) Text("© OpenStreetMap contributors · ODbL", style = MaterialTheme.typography.bodySmall)
                            }
                            if (markedSpam) {
                                Spacer(Modifier.height(8.dp))
                                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text("Spam · You previously marked this number as spam", color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(12.dp), textAlign = TextAlign.Center)
                                }
                            }
                            if (hasUsableNumber && !state.isConference && identity == null && unlocked && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) PublicNumberSearch(state.number)
                            Spacer(Modifier.height(12.dp))
                            if (state.otherCalls.isNotEmpty()) {
                                Text("Call waiting · ${state.otherCalls.size} other call(s)", color = MaterialTheme.colorScheme.tertiary)
                            }
                            IncomingIntelligence(intelligence, statsLoaded, profile, latestNote, unlocked && !getSystemService(KeyguardManager::class.java).isKeyguardLocked)
                            Spacer(Modifier.height(10.dp))
                            KeepScreenOnToggle(keepScreenOn) { enabled -> keepScreenOn = enabled; saveKeepScreenOn(enabled) }
                        }
                        Spacer(Modifier.height(10.dp))
                        IncomingCallContent(hasUsableNumber)
                    } else {
                    CallScreenHeader(state)
                    Spacer(Modifier.height(20.dp))
                    CallerIdentity(state, identity)
                    Spacer(Modifier.height(16.dp))
                    if (state.otherCalls.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(if(state.state == Call.STATE_RINGING || state.state == Call.STATE_SIMULATED_RINGING) "Call waiting" else "Other calls", style = MaterialTheme.typography.titleSmall)
                                state.otherCalls.forEach { other -> Text("${other.label} · ${when(other.state) { Call.STATE_ACTIVE -> "Connected"; Call.STATE_HOLDING -> "On hold"; Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> "Ringing"; else -> "Connecting" }}", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    when (state.state) {
                        Call.STATE_ACTIVE, Call.STATE_HOLDING -> {
                            KeepScreenOnToggle(
                                checked = keepScreenOn,
                                onCheckedChange = { enabled ->
                                    keepScreenOn = enabled
                                    saveKeepScreenOn(enabled)
                                }
                            )
                            Spacer(Modifier.height(16.dp))
                            ActiveCallContent(state, stats.takeIf { hasUsableNumber && intelligence != null })
                        }
                        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> {
                            KeepScreenOnToggle(
                                checked = keepScreenOn,
                                onCheckedChange = { enabled ->
                                    keepScreenOn = enabled
                                    saveKeepScreenOn(enabled)
                                }
                            )
                            Spacer(Modifier.height(16.dp))
                            DialingCallContent()
                        }
                        else -> Unit
                    }
                    }
                }
            }
        }
    }

    @Composable
    private fun DecorativeBackdrop() {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(230.dp)
                    .background(
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                        CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(180.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.07f),
                        CircleShape
                    )
            )
        }
    }

    @Composable
    private fun CallScreenHeader(state: CallUiState) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "RelayLink",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.68f),
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.8.sp
                )
                Text(
                    text = if (state.isIncoming) "Incoming call" else "Phone call",
                    color = MaterialTheme.colorScheme.onBackground,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            StatusPill(state)
        }
    }

    @Composable
    private fun CallerIdentity(state: CallUiState, identity: CallerIdentity?) {
        val callerLabel = if (state.isConference) "Conference call" else identity?.name ?: fallbackCallerName(state.numberPresentation)
        val presentedNumber = formatPresentedPhoneNumber(state.number, state.numberPresentation)
        val initial = identity?.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.first()
            ?.uppercaseChar()
            ?.toString()
            ?: "?"

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                modifier = Modifier
                    .size(76.dp)
                    .border(
                        BorderStroke(4.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                        CircleShape
                    ),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                shadowElevation = 8.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initial,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = callerLabel,
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = presentedNumber,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp
            )
            identity?.let { Text(it.source.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (state.isIncoming && !state.isConference && isUsablePhoneNumber(state.number, state.numberPresentation)) {
                when (state.verificationStatus) {
                    Connection.VERIFICATION_STATUS_PASSED -> Text("Number verification passed · not proof of identity", style = MaterialTheme.typography.bodySmall)
                    Connection.VERIFICATION_STATUS_FAILED -> Text("Number verification failed · possible spoofing", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else -> Unit
                }
            }
        }
    }

    @Composable
    private fun KeepScreenOnToggle(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.96f),
            contentColor = MaterialTheme.colorScheme.onSecondary,
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Keep screen on",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (checked) "Display stays awake for this call" else "Use the normal screen timeout",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.7f)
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
    private fun StatusPill(state: CallUiState) {
        val label = when (state.state) {
            Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> "RINGING"
            Call.STATE_ACTIVE -> "CONNECTED"
            Call.STATE_HOLDING -> "ON HOLD"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "CONNECTING"
            else -> "CALL"
        }

        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(999.dp),
            shadowElevation = 2.dp
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }

    @Composable
    private fun ColumnScope.IncomingCallContent(canManageNumber: Boolean) {

        Button(
            onClick = { CallSession.answer() },
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF19B879),
                contentColor = Color(0xFF052218)
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 5.dp)
        ) {
            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(22.dp))
            Text("  ANSWER", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (canManageNumber) {
                CallActionButton(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Block,
                    label = "Block",
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    onClick = {
                        val blocked = CallSession.blockNumber(this@CallActivity)
                        if (!blocked) {
                            Toast.makeText(
                                this@CallActivity,
                                "RelayLink could not add this number to Android's blocked list.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
            }
            CallActionButton(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.PhoneForwarded,
                label = "Voicemail",
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                onClick = { CallSession.sendToVoicemail() }
            )
            CallActionButton(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.CallEnd,
                label = "Reject",
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                onClick = { CallSession.reject() }
            )
        }
    }

    @Composable
    private fun ColumnScope.ActiveCallContent(state: CallUiState, stats: NumberStats?) {
        if (stats != null) {
            CallHistoryCard(stats, compact = true)
        } else {
            HistoryUnavailableCard()
        }
        Spacer(Modifier.height(16.dp))

        Text(
            text = "CALL CONTROLS",
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.64f),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.4.sp
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CallActionButton(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.MicOff,
                label = if (state.isMuted) "Unmute" else "Mute",
                containerColor = if (state.isMuted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                contentColor = if (state.isMuted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                onClick = { CallSession.toggleMute() }
            )
            CallActionButton(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.VolumeUp,
                label = if (state.isSpeaker) "Earpiece" else "Speaker",
                containerColor = if (state.isSpeaker) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                contentColor = if (state.isSpeaker) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                onClick = { CallSession.toggleSpeaker() }
            )
            CallActionButton(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.CallEnd,
                label = "Hang up",
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                onClick = { CallSession.hangUp() }
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = state.canHold, onClick = CallSession::toggleHold, modifier = Modifier.weight(1f)) { Text(if(state.state == Call.STATE_HOLDING) "Resume" else "Hold") }
            OutlinedButton(enabled = state.canSwap, onClick = CallSession::swap, modifier = Modifier.weight(1f)) { Text("Swap") }
            OutlinedButton(enabled = state.canMerge, onClick = CallSession::merge, modifier = Modifier.weight(1f)) { Text("Merge") }
        }
        var adding by remember { mutableStateOf(false) }
        var keypad by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = state.canAdd, onClick = { adding=true }, modifier = Modifier.weight(1f)) { Text("Add call") }
            OutlinedButton(enabled = state.state == Call.STATE_ACTIVE, onClick = { keypad=!keypad }, modifier = Modifier.weight(1f)) { Text(if(keypad) "Hide keypad" else "Keypad") }
        }
        if (keypad && state.state == Call.STATE_ACTIVE) {
            listOf("123","456","789","*0#").forEach { digits ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    digits.forEach { d -> OutlinedButton(onClick={ CallSession.dtmf(d) },modifier=Modifier.weight(1f)) { Text(d.toString()) } }
                }
            }
        }
        if (adding && state.canAdd) {
            var number by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest={ adding=false },title={ Text("Add another call") },text={
                OutlinedTextField(number,{number=it.filter { ch -> ch.isDigit() || ch in "+*#()- " }},label={Text("Phone number")},singleLine=true)
            },confirmButton={TextButton(enabled=number.isNotBlank(),onClick={
                if(!CallSession.addCall(number)) Toast.makeText(this@CallActivity,"Unable to add call.",Toast.LENGTH_SHORT).show()
                adding=false
            }){Text("Call")}},dismissButton={TextButton(onClick={adding=false}){Text("Cancel")}})
        }

    }

    @Composable
    private fun CallActionButton(
        modifier: Modifier,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        label: String,
        containerColor: Color,
        contentColor: Color,
        onClick: () -> Unit
    ) {
        Button(
            onClick = onClick,
            modifier = modifier.height(64.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(23.dp))
                Spacer(Modifier.height(5.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun ColumnScope.DialingCallContent() {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Connecting…",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "RelayLink will show call controls when the connection is ready.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.7f)
                )
            }
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = { CallSession.hangUp() },
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Icon(Icons.Default.CallEnd, contentDescription = null)
            Text("  HANG UP", style = MaterialTheme.typography.labelLarge)
        }
    }

    @Composable
    private fun CallHistoryCard(stats: NumberStats, compact: Boolean = false) {
        val totalText = when (stats.total) {
            0 -> "No previous calls in the last ${stats.days} days"
            1 -> "This number called once in the last ${stats.days} days"
            else -> "This number called ${stats.total} times in the last ${stats.days} days"
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = if (compact) 14.dp else 17.dp)
            ) {
                Text(
                    text = "CALL HISTORY",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.1.sp
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = totalText,
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Last call: ${formatLastCall(stats.lastCallMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f)
                )

                if (!compact) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatTile(Modifier.weight(1f), stats.missed, "Missed")
                        StatTile(Modifier.weight(1f), stats.rejected, "Rejected")
                        StatTile(Modifier.weight(1f), stats.answered, "Answered")
                    }
                }
            }
        }
    }


    @Composable
    private fun HistoryUnavailableCard() {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(
                    text = "CALL HISTORY",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.1.sp
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "Recent history unavailable for this caller",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }

    @Composable
    private fun StatTile(modifier: Modifier, value: Int, label: String) {
        Surface(
            modifier = modifier,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = value.toString(),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

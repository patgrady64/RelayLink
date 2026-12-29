package com.pgdevhouse.callerlens

import android.provider.BlockedNumberContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.BlockedNumberItem
import com.pgdevhouse.callerlens.data.BlockedNumberRepository
import com.pgdevhouse.callerlens.messaging.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ProtectionEntryCard(onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.Shield, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Column(Modifier.weight(1f)) {
                Text("Protection Center", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Spam, trusted senders and blocked numbers", style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}

@Composable
internal fun SpamWarning(message: SmsRow, state: ProtectionSnapshot, compact: Boolean = false) {
    if (state.isTrusted(message.sender)) return
    val assessment = remember(message.body) { assessSpam(message.body) }
    val manual = state.isManual(message.sender)
    if (!manual && (!state.options.enabled || !assessment.suspicious(state.options.sensitivity))) return
    val title = if (manual) "Marked spam" else assessment.level
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(Icons.Default.Warning, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
        Text(if (compact || manual) title else "$title · ${assessment.reasons.joinToString(" · ")}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
            maxLines = if (compact) 1 else 4, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProtectionToggle(title: String, description: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
        headlineContent = { Text(title) }, supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProtectionCenter(blockedCalls: Int?, onClose: () -> Unit, onSpam: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ProtectionStore(context) }
    val repo = remember(context) { BlockedNumberRepository(context) }
    val revision by ProtectionStore.revision.collectAsState()
    val state = remember(revision) { store.snapshot() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var number by rememberSaveable { mutableStateOf("") }
    var blocked by remember { mutableStateOf<List<BlockedNumberItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var canManage by remember { mutableStateOf(false) }
    var listAvailable by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf("Protection") }
    var clearHistory by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        loading = true
        canManage = BlockedNumberRepository.canManage(context)
        val result = if (canManage) repo.blockedNumbersResult() else null
        listAvailable = result != null
        blocked = result.orEmpty()
        loading = false
    }
    selected?.let { SenderProtectionDialog(it, onClose = { selected = null }, onChanged = { refresh++ }) }
    if (clearHistory) AlertDialog(onDismissRequest = { clearHistory = false }, title = { Text("Clear protection history?") },
        text = { Text("Only the local activity log is cleared. Messages, trust rules and blocked numbers are unchanged.") },
        confirmButton = { TextButton(onClick = { store.clearHistory(); clearHistory = false }) { Text("Clear history") } },
        dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("Cancel") } })
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text("Protection Center", style = MaterialTheme.typography.headlineSmall)
                    Text("Calls & messages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, "Refresh block list") }
            }
            ScrollableTabRow(selectedTabIndex = listOf("Protection", "Senders", "Activity").indexOf(page).coerceAtLeast(0), edgePadding = 12.dp) {
                listOf("Protection", "Senders", "Activity").forEach { name -> Tab(selected = page == name, onClick = { page = name }, text = { Text(name) }) }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page == "Protection") {
                    item {
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Default.Shield, null, Modifier.size(42.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(if (!state.options.enabled) "Automatic checks off" else if (state.options.quarantine) "Spam filtering on" else "Warnings active", style = MaterialTheme.typography.titleLarge)
                                        Text("Private, on-device message rules", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ProtectionMetric(if (loading || !listAvailable) "—" else blocked.size.toString(), "System blocks", Modifier.weight(1f))
                                    ProtectionMetric(state.events.count { it.action in listOf("Warning", "Sent to Spam", "Call warning") }.toString(), "Recent flags", Modifier.weight(1f))
                                    ProtectionMetric(blockedCalls?.toString() ?: "—", "Blocked calls in log", Modifier.weight(1f))
                                }
                                Button(onClick = onSpam, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Inbox, null); Spacer(Modifier.width(8.dp)); Text("Open Spam inbox") }
                            }
                        }
                    }
                    item {
                        Text("Message protection", style = MaterialTheme.typography.titleLarge)
                        Card {
                            ProtectionToggle("Suspicious message warnings", "Explain potentially risky links and scam patterns.", state.options.enabled) { store.setOptions(state.options.copy(enabled = it)) }
                            HorizontalDivider()
                            ProtectionToggle("Filter suspicious messages", "Opt in to review unknown direct senders in Spam. Saved messages are never deleted.", state.options.quarantine && state.options.enabled, state.options.enabled) { store.setOptions(state.options.copy(quarantine = it)) }
                        }
                    }
                    item {
                        Text("Sensitivity", style = MaterialTheme.typography.titleMedium)
                        SpamSensitivity.entries.forEach { level ->
                            Row(Modifier.fillMaxWidth().clickable(enabled = state.options.enabled) { store.setOptions(state.options.copy(sensitivity = level)) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = level == state.options.sensitivity, enabled = state.options.enabled, onClick = { store.setOptions(state.options.copy(sensitivity = level)) })
                                Column {
                                    Text(level.label, style = MaterialTheme.typography.titleSmall)
                                    Text(when (level) {
                                        SpamSensitivity.LOW -> "Flag only stronger combinations"
                                        SpamSensitivity.BALANCED -> "Flag common scam patterns"
                                        SpamSensitivity.HIGH -> "Flag more possible scams"
                                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Text("Rules may make mistakes. Automatic filtering leaves group chats, contacts, unknown contact status, and recognized verification or safety messages visible.", style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        OutlinedButton(onClick = { page = "Senders" }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.ManageAccounts, null); Spacer(Modifier.width(8.dp)); Text("Manage senders and blocks") }
                    }
                } else if (page == "Senders") {
                    item {
                        Text("Manage a sender", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(number, { number = it }, Modifier.fillMaxWidth(), label = { Text("Phone number or SMS sender") }, singleLine = true)
                        Button(enabled = protectionKey(number) != null, onClick = { selected = number.trim(); number = "" }, modifier = Modifier.fillMaxWidth()) { Text("Manage sender") }
                        Text("Trust and spam labels are local. Android blocking stops calls and messages before RelayLink receives them.", style = MaterialTheme.typography.bodySmall)
                        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                    item { Text("Blocked by Android", style = MaterialTheme.typography.titleMedium) }
                    if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (!listAvailable) item { Text("Block list unavailable. Set RelayLink as the default Phone or SMS app and refresh.") }
                    else if (blocked.isEmpty()) item { Text("No blocked numbers.") }
                    items(blocked, key = { "block:${it.id}" }) { entry ->
                        ListItem(headlineContent = { Text(entry.number) }, leadingContent = { Icon(Icons.Default.Block, null) },
                            trailingContent = { TextButton(onClick = {
                                scope.launch {
                                    val ok = repo.unblock(entry)
                                    message = if (ok) "Number unblocked." else "Android could not unblock that number."
                                    refresh++
                                }
                            }) { Text("Unblock") } })
                    }
                    item { Text("Trusted senders", style = MaterialTheme.typography.titleMedium) }
                    if (state.trusted.isEmpty()) item { Text("No trusted senders yet.") }
                    items(state.trusted.toList(), key = { "trust:${it.first}" }) { (_, sender) ->
                        ListItem(headlineContent = { Text(sender) }, leadingContent = { Icon(Icons.Default.VerifiedUser, null) },
                            trailingContent = { TextButton(onClick = { store.removeTrust(sender) }) { Text("Remove") } })
                    }
                    item { Text("Marked spam", style = MaterialTheme.typography.titleMedium) }
                    if (state.manual.isEmpty()) item { Text("No manually marked senders.") }
                    items(state.manual.toList(), key = { "manual:${it.first}" }) { (_, sender) ->
                        ListItem(headlineContent = { Text(sender) }, leadingContent = { Icon(Icons.Default.Warning, null) },
                            trailingContent = { TextButton(onClick = { selected = sender }) { Text("Review") } })
                    }
                } else {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Recent protection activity", style = MaterialTheme.typography.titleLarge)
                                Text("Last 100 local events · no message contents", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(enabled = state.events.isNotEmpty(), onClick = { clearHistory = true }) { Text("Clear") }
                        }
                    }
                    if (state.events.isEmpty()) item { Text("No protection activity yet. New suspicious messages and manual rules will appear here.") }
                    items(state.events) { event ->
                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (event.action == "Trusted") Icons.Default.VerifiedUser else Icons.Default.Shield, null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(event.action, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(event.time)), style = MaterialTheme.typography.labelSmall)
                                }
                                Text(event.sender, style = MaterialTheme.typography.bodyMedium)
                                if (event.reasons.isNotEmpty()) Text(event.reasons.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProtectionMetric(value: String, label: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun SenderProtectionDialog(sender: String, onClose: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ProtectionStore(context) }
    val repository = remember(context) { BlockedNumberRepository(context) }
    val revision by ProtectionStore.revision.collectAsState()
    val state = remember(revision) { store.snapshot() }
    val scope = rememberCoroutineScope()
    var blocked by remember(sender) { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canBlock = ordinaryProtectionPhone(sender) && BlockedNumberRepository.canManage(context)
    LaunchedEffect(sender, canBlock) {
        blocked = if (canBlock) withContext(Dispatchers.IO) { runCatching { BlockedNumberContract.isBlocked(context, sender) }.getOrNull() } else null
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Block calls and messages?") },
            text = { Text("Android may discard future calls and messages from $sender before RelayLink can save them. They will not appear in the Spam inbox. Existing history is unchanged.") },
            confirmButton = { TextButton(onClick = {
                confirm = false; busy = true
                scope.launch {
                    val ok = repository.block(sender)
                    if (ok) { blocked = true; onChanged() } else error = "Android could not block this number."
                    busy = false
                }
            }) { Text("Block number", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
        return
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Sender protection") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(sender, style = MaterialTheme.typography.titleMedium)
            if (blocked == true) Text("Blocked by Android. Trust does not unblock the number.", color = MaterialTheme.colorScheme.error)
            if (state.isManual(sender)) Text("Marked as spam · direct conversations in Spam", color = MaterialTheme.colorScheme.error)
            if (state.isTrusted(sender)) Text("Trusted sender · automatic checks bypassed", color = MaterialTheme.colorScheme.primary)
            state.reviews.values.firstOrNull { protectionKey(it.sender) == protectionKey(sender) }?.let { Text(it.reason, style = MaterialTheme.typography.bodySmall) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !busy, onClick = { if (store.trust(sender)) { onChanged(); onClose() } }, modifier = Modifier.fillMaxWidth()) { Text("Mark safe & trust sender") }
            OutlinedButton(enabled = !busy, onClick = { if (store.setSpam(sender, !state.isManual(sender))) { onChanged(); onClose() } }, modifier = Modifier.fillMaxWidth()) { Text(if (state.isManual(sender)) "Remove spam label" else "Mark as spam") }
            Text("Marking spam retains direct messages for review, and group chats remain visible. Calls from marked numbers show a warning.", style = MaterialTheme.typography.bodySmall)
            if (state.isTrusted(sender)) TextButton(enabled = !busy, onClick = { store.removeTrust(sender); onChanged() }) { Text("Remove trust") }
            HorizontalDivider()
            if (canBlock && blocked != null) {
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    if (blocked != true) confirm = true
                    else {
                        busy = true
                        scope.launch {
                            val ok = repository.unblock(sender)
                            if (ok) { blocked = false; onChanged() } else error = "Android could not unblock this number."
                            busy = false
                        }
                    }
                }) { Text(if (blocked == true) "Unblock in Android" else "Block in Android") }
            } else Text("System blocking requires default Phone or SMS access and an eligible phone number.", style = MaterialTheme.typography.bodySmall)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Done") } })
}

package com.pgdevhouse.callerlens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import android.os.Bundle
import android.provider.CallLog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.*
import kotlinx.coroutines.CancellationException

internal class SpeedDialStore(context: Context) {
    private val prefs = context.getSharedPreferences("caller_lens_speed_dial", Context.MODE_PRIVATE)
    fun number(key: String): String? = prefs.getString("number_$key", null)
    fun name(key: String): String? = prefs.getString("name_$key", null)
    fun assign(key: String, name: String, number: String) {
        require(key in (2..9).map(Int::toString))
        prefs.edit().putString("name_$key", name).putString("number_$key", number).apply()
    }
    fun remove(key: String) { prefs.edit().remove("name_$key").remove("number_$key").apply() }
}

@Composable
internal fun DialSuggestions(number: String, contacts: List<PhoneContact>, onSelect: (String) -> Unit) {
    val matches = remember(number, contacts) {
        contacts.asSequence().flatMap { c -> c.numbers.asSequence().filter { DialSearch.matches(c.name, it.number, number) }.map { c to it } }.take(5).toList()
    }
    if (matches.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Matching contacts", style = MaterialTheme.typography.titleSmall)
            matches.forEach { (contact, phone) ->
                Row(Modifier.fillMaxWidth().clickable { onSelect(phone.number) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(contact.name); Text("${phone.label} · ${formatPhoneNumber(phone.number)}", style = MaterialTheme.typography.bodySmall) }
                    TextButton(onClick = { onSelect(phone.number) }) { Text("Select") }
                }
            }
        }
    }
}

@Composable
internal fun SpeedDialDialog(key: String, store: SpeedDialStore, contacts: List<PhoneContact>, onDismiss: () -> Unit, onChanged: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(store.number(key).orEmpty()) }
    val choices = remember(contacts, query) { contacts.flatMap { c -> c.numbers.map { c to it } }.filter { (c,p) -> c.name.contains(query, true) || p.number.contains(query) } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Speed dial $key") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hold $key on an empty keypad to call the saved number.")
            OutlinedTextField(query, { query = it }, label = { Text("Find a contact") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max = 200.dp)) {
                items(choices) { (c,p) ->
                    ListItem(headlineContent = { Text(c.name) }, supportingContent = { Text(p.number) }, modifier = Modifier.clickable { store.assign(key,c.name,p.number); onChanged(); onDismiss() })
                }
            }
            OutlinedTextField(manual, { manual = it }, label = { Text("Or enter a number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (store.number(key) != null) TextButton(onClick = { store.remove(key); onChanged(); onDismiss() }) { Text("Remove assignment") }
        }
    }, confirmButton = { TextButton(enabled = manual.isNotBlank() && manual.all { it.isDigit() || it in "+*#()- ." }, onClick = { store.assign(key,manual,manual); onChanged(); onDismiss() }) { Text("Save number") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

internal fun dialVoicemail(context: Context, overrideNumber: String = "") {
    try {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val account = runCatching { telecom.getDefaultOutgoingPhoneAccount("tel") }.getOrNull()
        val number = overrideNumber.ifBlank { account?.let { runCatching { telecom.getVoiceMailNumber(it) }.getOrNull() }.orEmpty() }
        val uri = if (number.isNotBlank()) Uri.fromParts("tel", number, null) else Uri.parse("voicemail:")
        if (!hasPermission(context, Manifest.permission.CALL_PHONE)) {
            Toast.makeText(context,"Grant phone permission first.",Toast.LENGTH_LONG).show(); return
        }
        val extras = Bundle().apply { if (account != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account) }
        telecom.placeCall(uri, extras)
    } catch (_: Exception) { Toast.makeText(context,"Couldn't open carrier voicemail. Set your mailbox number manually.",Toast.LENGTH_LONG).show() }
}

@Composable
internal fun VoicemailScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("caller_lens_voicemail", Context.MODE_PRIVATE) }
    var number by remember { mutableStateOf(prefs.getString("number", "").orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) dialVoicemail(context, number) }
    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Voicemail", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Carrier mailbox", style = MaterialTheme.typography.titleLarge)
                Text(if (number.isBlank()) "Uses the voicemail number configured by your carrier." else "Custom mailbox: $number")
                Button(onClick = { if (hasPermission(context,Manifest.permission.CALL_PHONE)) dialVoicemail(context,number) else permission.launch(Manifest.permission.CALL_PHONE) }) { Text("Call voicemail") }
                TextButton(onClick = { editing = true }) { Text("Configure mailbox number") }
                Text("Listen to and manage messages using your carrier's prompts. Visual voicemail messages and playback are not available in DialSpace yet.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (editing) {
        var draft by remember { mutableStateOf(number) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Mailbox number") }, text = { OutlinedTextField(draft, { draft = it }, label = { Text("Blank uses carrier default") }, singleLine = true) }, confirmButton = { TextButton(enabled = draft.all { it.isDigit() || it in "+*#()- ." }, onClick = { number = draft.trim(); prefs.edit().putString("number",number).apply(); editing = false }) { Text("Save") } }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
    }
}

@Composable
internal fun ContactHistory(contact: PhoneContact) {
    val context = LocalContext.current
    val granted = hasPermission(context,Manifest.permission.READ_CALL_LOG)
    var entries by remember(contact) { mutableStateOf<List<CallHistoryEntry>?>(null) }
    var failed by remember(contact) { mutableStateOf(false) }
    LaunchedEffect(contact, granted) {
        if (granted) try { entries = CallLogRepository(context).historyFor(contact.numbers.map { it.number }) } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
    }
    Text("Call history", style = MaterialTheme.typography.titleMedium)
    Text("Up to 200 calls across saved numbers in the last year.", style = MaterialTheme.typography.bodySmall)
    when {
        !granted -> Text("Grant call-log permission in Settings to view history.")
        failed -> Text("Couldn't read call history.")
        entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        entries!!.isEmpty() -> Text("No recorded calls in the last 365 days.")
        else -> entries!!.forEach { e ->
            val type = when(e.type) { CallLog.Calls.INCOMING_TYPE -> "Incoming"; CallLog.Calls.OUTGOING_TYPE -> "Outgoing"; CallLog.Calls.MISSED_TYPE -> "Missed"; CallLog.Calls.REJECTED_TYPE -> "Rejected"; CallLog.Calls.BLOCKED_TYPE -> "Blocked"; else -> "Other" }
            Column(Modifier.padding(vertical = 4.dp)) {
                Text("$type · ${formatLastCall(e.date)}")
                Text("${formatPhoneNumber(e.number)} · ${e.duration / 60}m ${e.duration % 60}s", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

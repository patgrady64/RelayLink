package com.pgdevhouse.callerlens

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.messaging.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class LabBubble(val text: String, val media: MmsPart?, val incoming: Boolean, val status: String)

@Composable
internal fun MessagingLab(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var to by remember { mutableStateOf("5550100") }
    var body by remember { mutableStateOf("") }
    var media by remember { mutableStateOf<MmsPart?>(null) }
    var history by remember { mutableStateOf(emptyList<LabBubble>()) }
    var failNext by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var confirmSms by remember { mutableStateOf(false) }
    var smsResult by remember { mutableStateOf("") }
    var receiveResult by remember { mutableStateOf("") }
    var captured by remember { mutableStateOf(emptyList<File>()) }
    var selectedCapture by remember { mutableStateOf<File?>(null) }
    var capturedParts by remember { mutableStateOf<List<MmsPart>?>(null) }
    var loadedCapture by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val recipients = mmsRecipients(to)
    val realRecipients = recipients.orEmpty().all { it.removePrefix("+").length >= 10 } && !recipients.isNullOrEmpty()
    val canSend = !busy && recipients != null && (body.isNotBlank() || media != null)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true; error = null
            try { media = readMmsPart(context, uri) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Attachment could not be read" }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            result = runCatching { File(context.noBackupFilesDir, MMS_RESULT).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
            val snapshot = withContext(Dispatchers.IO) {
                val status = runCatching { File(context.noBackupFilesDir, MMS_RECEIVE_RESULT).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
                status to receivedMmsFiles(context).take(20)
            }
            receiveResult = snapshot.first; captured = snapshot.second
            delay(1000)
        }
    }
    BackHandler(enabled = !busy) { onClose() }
    if (confirmSms) AlertDialog(onDismissRequest = { confirmSms = false }, title = { Text("Send real SMS?") }, text = { Text("Send a carrier text to ${recipients.orEmpty().singleOrNull().orEmpty()}. This is not a simulation. Use your own Google Voice number or another number you control.") }, confirmButton = {
        TextButton(onClick = {
            confirmSms = false
            val number = recipients?.singleOrNull() ?: return@TextButton
            val text = body
            scope.launch {
                busy = true; error = null
                try { SmsRepository(context).send(number, text); smsResult = "Submitted to carrier. Close Lab and open the real conversation to check status and replies." }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "SMS submission failed" }
                finally { busy = false }
            }
        }) { Text("Send real SMS") }
    }, dismissButton = { TextButton(onClick = { confirmSms = false }) { Text("Cancel") } })
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Send real carrier MMS?") }, text = { Text("This is NOT a simulation. Your carrier may charge for this test, and it will contact ${recipients.orEmpty().joinToString()}. Use only a number you own and a test SIM. Incoming MMS is not fully supported; this test does not save a native sent-history row.") }, confirmButton = {
        TextButton(onClick = {
            confirm = false
            val addresses = recipients ?: return@TextButton
            val text = body; val part = media
            scope.launch {
                busy = true; error = null
                try { sendTestMms(context, addresses, text, listOfNotNull(part)) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Carrier submission failed" }
                finally { busy = false }
            }
        }) { Text("Send real MMS") }
    }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    Column(Modifier.fillMaxSize().padding(16.dp).imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Messaging Lab", style = MaterialTheme.typography.headlineSmall)
            TextButton(enabled = !busy, onClick = onClose) { Text("Close") }
        }
        Text("Simulation by default. No SIM, SMS permissions, default-app change or real recipient required. Lab messages stay in memory and disappear when you leave.")
        OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth(), label = { Text("Test recipients (comma separated)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), enabled = !busy)
        if (recipients == null) Text("Enter up to 10 valid numbers.", color = MaterialTheme.colorScheme.error)
        OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), label = { Text("Test message") }, minLines = 2, enabled = !busy)
        OutlinedButton(enabled = !busy, onClick = { picker.launch(arrayOf("image/jpeg", "image/png", "image/gif", "video/mp4", "video/3gpp")) }, modifier = Modifier.fillMaxWidth()) { Text("Attach photo or short video") }
        media?.let { part ->
            MediaPreview(part)
            Text("${part.mime} · ${part.bytes.size} bytes")
            TextButton(enabled = !busy, onClick = { media = null }) { Text("Remove attachment") }
        }
        Text("MMS preview limit: 280 KB including headers. Pick small files; automatic compression is not implemented yet.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(failNext, { failNext = it }, enabled = !busy)
            Text("Simulate a failed send", modifier = Modifier.padding(top = 12.dp))
        }
        Button(enabled = canSend, modifier = Modifier.fillMaxWidth(), onClick = {
            val addresses = recipients ?: return@Button
            error = null
            try {
                val mms = media != null || addresses.size > 1
                val size = if (mms) encodeMms(addresses, body, listOfNotNull(media), "lab-001").size else body.toByteArray().size
                history = (history + LabBubble(body, media, false, if (failNext) "Simulated failure · draft kept" else "Simulated ${if (mms) "MMS" else "SMS"} sent · $size bytes")).takeLast(30)
                if (!failNext) { body = ""; media = null }
                failNext = false
            } catch (e: Exception) { error = e.message ?: "Unable to encode message" }
        }) { Text("Simulate send — no carrier") }
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            history = (history + LabBubble("This is a simulated reply from the test recipient.", media, true, "Simulated incoming ${if (media != null) "MMS" else "SMS"}")).takeLast(30)
        }) { Text("Simulate incoming reply") }
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        if (history.isNotEmpty()) {
            Text("Test conversation", style = MaterialTheme.typography.titleMedium)
            history.forEach { msg ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.incoming) Arrangement.Start else Arrangement.End) {
                    Card(Modifier.fillMaxWidth(.86f), colors = CardDefaults.cardColors(containerColor = if (msg.incoming) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(12.dp)) {
                            if (msg.text.isNotBlank()) Text(msg.text)
                            msg.media?.let { MediaPreview(it) }
                            Text(msg.status, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            TextButton(onClick = { history = emptyList() }) { Text("Clear lab conversation") }
        }
        HorizontalDivider()
        Text("Live carrier tests", style = MaterialTheme.typography.titleMedium)
        Text("Use your own Google Voice number. Open voice.google.com on your computer to check delivery and reply to your cellular number. The Lab simulation above never contacts anyone.")
        OutlinedButton(enabled = canSend && realRecipients && smsReady(context) && recipients?.size == 1 && media == null && body.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = { confirmSms = true }) { Text("Send real carrier SMS (test only)") }
        if (smsResult.isNotBlank()) Text(smsResult)
        Text("Carrier MMS experiment", style = MaterialTheme.typography.titleMedium)
        Text("Test SIM only. Requires RelayLink to hold the SMS role and permissions. Native MMS and group conversations are experimental; carrier interoperability and full MMS delivery reports are unfinished. Keep your normal messaging app as default on your main phone.", color = MaterialTheme.colorScheme.error)
        if (!smsReady(context)) Text("Native test role not active. You can still use all simulation features.")
        OutlinedButton(enabled = canSend && realRecipients && smsReady(context) && (media != null || (recipients?.size ?: 0) > 1) && !result.startsWith("Submitted"), modifier = Modifier.fillMaxWidth(), onClick = { confirm = true }) { Text("Send real carrier MMS (test only)") }
        if (result.isNotBlank()) Text(result)
        HorizontalDivider()
        Text("Incoming MMS captures", style = MaterialTheme.typography.titleMedium)
        Text("Downloaded original PDUs are retained privately for diagnosis; supported new messages are also saved to Android’s MMS provider when possible. A successful download is not proof of full MMS compatibility.")
        if (receiveResult.isNotBlank()) Text(receiveResult)
        if (captured.isEmpty()) Text("No downloaded MMS captures yet.")
        captured.forEachIndexed { index, file ->
            OutlinedButton(enabled = !busy, onClick = {
                selectedCapture = file; loadedCapture = false; capturedParts = null
                scope.launch {
                    busy = true
                    try {
                        capturedParts = withContext(Dispatchers.IO) { runCatching { decodeRetrievedMms(file.readBytes()) }.getOrNull() }
                        loadedCapture = true
                    } finally { busy = false }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Capture ${index + 1} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.lastModified()))} · ${file.length()} bytes") }
        }
        if (loadedCapture && selectedCapture != null) {
            val parts = capturedParts
            if (parts == null) Text("Unsupported PDU encoding. Original downloaded data retained for diagnosis.")
            else parts.forEach { part ->
                if (part.mime == "text/plain") Text(part.bytes.toString(Charsets.UTF_8))
                else if (part.mime.startsWith("image/") || part.mime.startsWith("video/")) MediaPreview(part)
                else Text("${part.mime} · ${part.bytes.size} bytes")
            }
        }
        TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) { Text("Android default app settings · restore normal SMS app") }
    }
}

@Composable
internal fun MediaPreview(part: MmsPart, maxHeight: androidx.compose.ui.unit.Dp = 200.dp) {
    val bitmap = remember(part) {
        if (!part.mime.startsWith("image/")) null else runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(part.bytes, 0, part.bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
            BitmapFactory.decodeByteArray(part.bytes, 0, part.bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) Image(bitmap, contentDescription = "Image attachment", modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight))
    else Text(if (part.mime.startsWith("video/")) "Video attachment · ${part.bytes.size} bytes (playback not implemented)" else "Image attachment · preview unavailable")
}

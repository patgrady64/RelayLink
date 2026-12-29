package com.pgdevhouse.callerlens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.messaging.ReceptionDiagnostics
import kotlinx.coroutines.delay

@Composable
internal fun ReceptionDiagnosticsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var report by remember { mutableStateOf(ReceptionDiagnostics.snapshot(context)) }
    LaunchedEffect(Unit) {
        while (true) { report = ReceptionDiagnostics.snapshot(context); delay(1000) }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Reception diagnostics") }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Reset the counters, then send a fresh plain SMS and a separate small picture from your own Google Voice number to your cellular number. This panel updates automatically.")
            Text(report, style = MaterialTheme.typography.bodySmall)
            Text("SMS_DELIVER is the default-app delivery; SMS_RECEIVED is a diagnostic signal only. If delivery is observed but saving fails, share the report. No message content or phone numbers are recorded.")
            OutlinedButton(onClick = { ReceptionDiagnostics.reset(context); report = ReceptionDiagnostics.snapshot(context) }, modifier = Modifier.fillMaxWidth()) { Text("Reset counters") }
            OutlinedButton(onClick = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reception diagnostics", ReceptionDiagnostics.snapshot(context))) }, modifier = Modifier.fillMaxWidth()) { Text("Copy diagnostics") }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Done") } })
}

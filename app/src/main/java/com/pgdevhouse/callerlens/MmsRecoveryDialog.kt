package com.pgdevhouse.callerlens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.messaging.PendingMms
import com.pgdevhouse.callerlens.messaging.recoverMms
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MmsRecoveryDialog(items: List<PendingMms>, onClose: () -> Unit, onSetup: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("MMS recovery") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 410.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(if (items.isEmpty()) "No pending messages." else
                        "Retry uses your carrier’s data connection. Recheck reads a saved message on this device. Neither sends a reply.")
                }
                if (result.isNotBlank()) item { Text(result, color = MaterialTheme.colorScheme.primary) }
                items(items, key = { it.id }) { item ->
                    HorizontalDivider()
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.time)),
                        style = MaterialTheme.typography.titleSmall)
                    Text(item.detail)
                    if (!item.busy) OutlinedButton(enabled = working == null, onClick = {
                        working = item.id
                        scope.launch {
                            try { result = withContext(Dispatchers.IO) { recoverMms(context, item.id) } }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { result = "Unable to recover this message. Check your SIM and permissions. If it expired, ask the sender to resend." }
                            finally { working = null; onRefresh() }
                        }
                    }) { Text(if (working == item.id) "Checking…" else if (item.downloaded) "Recheck saved MMS" else "Retry download") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onSetup) { Text("Group messaging setup") } },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } })
}

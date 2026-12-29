package com.pgdevhouse.callerlens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun DeepLookupResults(number: String) {
    val context = LocalContext.current
    var result by remember(number) { mutableStateOf<DeepResult?>(null) }
    var loaded by remember(number) { mutableStateOf(false) }
    val revision by DeepLookupStore.revision.collectAsState()
    var downloading by remember { mutableStateOf(false) }
    LaunchedEffect(number, revision) { result = DeepLookupStore.find(context, number); loaded = true }
    if (!loaded) { Text("Checking offline sources…"); return }
    val r = result ?: run { Text("Offline lookup unavailable."); return }
    Text("Number intelligence", style = MaterialTheme.typography.titleMedium)
    r.details?.let { d ->
        Text(listOf(d.country, d.region, d.type).filter { it.isNotBlank() }.distinct().joinToString(" · "))
        if (d.carrier.isNotBlank()) Text("Original carrier: ${d.carrier}")
        Text(if (d.valid) "Valid numbering pattern" else "Numbering pattern not validated", style = MaterialTheme.typography.bodySmall)
        Text("Region and original carrier are numbering metadata, not the caller's location or current carrier.", style = MaterialTheme.typography.bodySmall)
    } ?: Text("Number metadata unavailable.")
    HorizontalDivider()
    Text("Public business directory", style = MaterialTheme.typography.titleMedium)
    if (r.businesses.isEmpty()) Text(if (r.packs.any { it.source == DataSource.OSM }) "No listing in installed pack" else "No business pack installed")
    else r.businesses.take(10).forEach { hit -> Text("${hit.name}${if (hit.category.isBlank()) "" else " · ${hit.category}"}") }
    PackDownloadAction(DataSource.OSM, r.packs.any { it.source == DataSource.OSM }, !downloading, { downloading = it })
    if (r.businesses.size > 10) Text("Additional matches omitted")
    if (r.businesses.isNotEmpty()) Text(if (r.businessName != null) "Single matching name · unverified" else "Multiple matching names · ambiguous", style = MaterialTheme.typography.bodySmall)
    r.packs.firstOrNull { it.source == DataSource.OSM }?.let { Text(it.coverage, style = MaterialTheme.typography.bodySmall) }
    Text("© OpenStreetMap contributors · ODbL · openstreetmap.org/copyright", style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("Public complaint history", style = MaterialTheme.typography.titleMedium)
    for ((source, hit) in listOf(DataSource.FTC to r.ftc, DataSource.FCC to r.fcc)) {
        val pack = r.packs.firstOrNull { it.source == source }
        Text("${source.label}: " + when { pack == null -> "No pack installed"; hit == null -> "No reports in installed pack"; else -> "${hit.count} reports" })
        key(source) { PackDownloadAction(source, pack != null, !downloading, { downloading = it }) }
        if (hit != null) Text(listOf("Latest: ${hit.latest.ifBlank { "unknown" }}", hit.category.takeIf { it.isNotBlank() }, if (source == DataSource.FTC) "Reported robocalls: ${hit.robocalls}" else null).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (pack != null) Text(pack.coverage, style = MaterialTheme.typography.bodySmall)
    }
    Text("Reports are unverified; numbers can be spoofed. No reports does not mean safe. No automatic blocking.", style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
}

private fun launchSource(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Composable
internal fun DeepLookupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("deep_lookup_settings", Context.MODE_PRIVATE) }
    var maxMiB by remember { mutableStateOf(prefs.getInt("pack_limit",25).takeIf { it in listOf(10,25,50,100) } ?: 25) }
    var interval by remember { mutableStateOf(prefs.getInt("refresh_days",7).takeIf { it in listOf(7,30,90) } ?: 7) }
    var packs by remember { mutableStateOf<List<PackInfo>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var clearSource by remember { mutableStateOf<DataSource?>(null) }
    suspend fun refresh() { packs = withContext(Dispatchers.IO) { runCatching { DeepLookupStore(context).use { it.packs() } }.getOrDefault(emptyList()) } }
    val revision by DeepLookupStore.revision.collectAsState()
    LaunchedEffect(revision) { refresh() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true; message = "Importing…"
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { input -> DeepLookupStore(context).use { it.importPack(input,maxMiB) } } ?: error("Unable to open file") }
                }
                message = outcome.fold({ "Imported ${it.rows} ${it.source.label} entries." }, { "Import failed: ${it.message ?: "Invalid file"}" })
                refresh(); busy = false
            }
        }
    }
    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && !busy) {
            busy = true; message = "Indexing official CSV files…"
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = complaintPack(uris.distinct().map { uri -> { context.contentResolver.openInputStream(uri) ?: error("Unable to open CSV") } }, maxMiB)
                        bytes.inputStream().use { input -> DeepLookupStore(context).use { it.importPack(input,maxMiB) } }
                    }
                }
                message = outcome.fold({ "Imported ${it.rows} ${it.source.label} entries." }, { "CSV import failed: ${it.message ?: "Invalid file"}" })
                refresh(); busy = false
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Deep Lookup data packs", style = MaterialTheme.typography.titleMedium)
            Text("Download and install free public data here, or import files manually. Automatic caller lookup stays on your device.", style = MaterialTheme.typography.bodySmall)
            for (source in DataSource.entries) {
                val p = packs.firstOrNull { it.source == source }
                Text(source.label, style = MaterialTheme.typography.titleSmall)
                if (p == null) Text("Not installed") else {
                    Text("${p.rows} entries · ${p.coverage}", style = MaterialTheme.typography.bodySmall)
                    Text("Imported ${DateFormat.getDateInstance().format(Date(p.imported))}" + if (System.currentTimeMillis()-p.imported >= interval*86400000L) " · refresh due" else "", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = { clearSource = source }) { Text("Remove ${source.label} pack") }
                }
                PackDownloadAction(source, p != null, !busy, { busy = it })
                HorizontalDivider()
            }
            Text("Import size limit (per pack)")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf(10,25,50,100).forEach { n -> FilterChip(selected=maxMiB==n,onClick={ maxMiB=n; prefs.edit().putInt("pack_limit",n).apply() },label={Text("$n MB")},enabled=!busy) } }
            Text("Refresh due indicator (manual updates)")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf(7,30,90).forEach { n -> FilterChip(selected=interval==n,onClick={ interval=n; prefs.edit().putInt("refresh_days",n).apply() },label={Text("$n d")}) } }
            Button(enabled=!busy,onClick={picker.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()) { Text("Import or update data pack") }
            OutlinedButton(enabled=!busy,onClick={csvPicker.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()) { Text("Import FTC or FCC CSV files") }
            Text("Choose files from one agency at a time. Each import replaces that agency’s previous snapshot; avoid overlapping files.",style=MaterialTheme.typography.bodySmall)
            if (message.isNotBlank()) Text(message, style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={launchSource(context,"https://www.ftc.gov/policy-notices/open-government/data-sets/do-not-call-data")}) { Text("FTC public data") }
            TextButton(onClick={launchSource(context,"https://opendata.fcc.gov/Consumer/Consumer-Complaints-Data-Unwanted-Calls/vakf-fz8e")}) { Text("FCC public data") }
            TextButton(onClick={launchSource(context,"https://www.openstreetmap.org/copyright")}) { Text("OpenStreetMap attribution and license") }
        }
    }
    clearSource?.let { source -> AlertDialog(onDismissRequest={clearSource=null}, title={Text("Remove ${source.label} data?")}, text={Text("Your contacts, notes and personal spam labels will not change.")}, confirmButton={ TextButton(onClick={clearSource=null; busy=true; scope.launch { val outcome=withContext(Dispatchers.IO){runCatching{DeepLookupStore(context).use{it.clear(source)}}}; message=if(outcome.isSuccess) "Pack removed" else "Removal failed"; refresh(); busy=false }}){Text("Remove")} }, dismissButton={TextButton(onClick={clearSource=null}){Text("Cancel")}}) }
}

/** Shared download control, available both in Settings and in Deep Lookup results. */
@Composable
private fun PackDownloadAction(source: DataSource, installed: Boolean, enabled: Boolean, onBusyChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("deep_lookup_settings", Context.MODE_PRIVATE) }
    var busy by remember(source) { mutableStateOf(false) }
    var status by remember(source) { mutableStateOf("") }
    var confirm by remember(source) { mutableStateOf(false) }
    var region by remember(source) { mutableStateOf(osmRegions.firstOrNull { it.slug == prefs.getString("osm_region", "maryland") } ?: osmRegions.first()) }
    var regionMenu by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val busyCallback by rememberUpdatedState(onBusyChange)
    // Keep controls in the current screen; closing it cancels an in-progress download.
    if (!busy) {
        OutlinedButton(enabled = enabled, onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
            Text((if (installed) "Update " else "Download ") + source.label + " pack")
        }
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = { task?.cancel() }) { Text("Cancel download") }
    }
    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Download ${source.label} data") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(when(source) {
                DataSource.FTC -> "Downloads the seven most recent available FTC daily complaint files."
                DataSource.FCC -> "Downloads FCC complaints with an issue date in the last 30 days."
                DataSource.OSM -> "Downloads a regional OpenStreetMap extract from Geofabrik and indexes public business phone listings on your device. The extract may be hundreds of MB. Wi-Fi is recommended."
            })
            if (source == DataSource.OSM) {
                Box {
                    OutlinedButton(onClick = { regionMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(region.label + " ▾") }
                    DropdownMenu(expanded = regionMenu, onDismissRequest = { regionMenu = false }) {
                        osmRegions.forEach { option -> DropdownMenuItem(text = { Text(option.label) }, onClick = { region = option; regionMenu = false }) }
                    }
                }
                Text("One region at a time; up to 350 MB of source data. Larger regions may need the desktop builder. © OpenStreetMap contributors, ODbL.", style = MaterialTheme.typography.bodySmall)
            }
            Text("Free, no account or API key. Replaces this source's previous snapshot only after successful installation. No caller number is sent.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {
        TextButton(enabled = enabled && !busy, onClick = {
            confirm = false; busy = true; busyCallback(true); status = "Connecting…"
            val limit = prefs.getInt("pack_limit", 25).takeIf { it in listOf(10,25,50,100) } ?: 25
            val chosen = region
            if (source == DataSource.OSM) prefs.edit().putString("osm_region", chosen.slug).apply()
            task = scope.launch {
                try {
                    val installedPack = downloadLookupPack(context, source, chosen, limit) { status = it }
                    status = "Installed ${installedPack.rows} entries. Ready for offline lookup."
                } catch (e: CancellationException) {
                    status = "Download cancelled"; throw e
                } catch (e: Exception) {
                    status = "Download failed: ${e.message ?: "Source unavailable"}. Previous installed data kept if replacement did not complete."
                } finally { busy = false; busyCallback(false) }
            }
        }) { Text("Download & install") }
    }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

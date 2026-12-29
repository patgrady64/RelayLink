package com.pgdevhouse.callerlens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.*
import java.text.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException

private fun dateLabel(time: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))
internal fun durationLabel(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds.coerceAtLeast(0)}s"
}
private fun journalName(entry: JournalEntry) = entry.name.takeIf { it.isNotBlank() } ?: formatPhoneNumber(entry.number)

@Composable
internal fun IntelligenceHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back to Recents") }
        Column { Text(title, style = MaterialTheme.typography.headlineMedium); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun JournalEditor(entry: JournalEntry, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val store = remember { JournalStore(context) }
    var note by rememberSaveable(entry.id) { mutableStateOf(entry.note) }
    var tags by rememberSaveable(entry.id) { mutableStateOf(entry.tags) }
    var reminder by rememberSaveable(entry.id) { mutableStateOf(entry.reminder) }
    var completed by rememberSaveable(entry.id) { mutableStateOf(entry.completed) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Call Journal") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(journalName(entry), style = MaterialTheme.typography.titleMedium)
            Text(dateLabel(entry.callDate), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(note, { note = it.take(4000) }, label = { Text("Call notes") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tags, { tags = it.take(200) }, label = { Text("Tags (comma separated)") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                val chosen = Calendar.getInstance().apply { timeInMillis = if (reminder > 0) reminder else System.currentTimeMillis() + 3600000 }
                DatePickerDialog(context, { _, y, m, d ->
                    chosen.set(y,m,d)
                    TimePickerDialog(context, { _, h, min ->
                        chosen.set(Calendar.HOUR_OF_DAY,h); chosen.set(Calendar.MINUTE,min); chosen.set(Calendar.SECOND,0); chosen.set(Calendar.MILLISECOND,0)
                        reminder = chosen.timeInMillis; completed = false
                    }, chosen.get(Calendar.HOUR_OF_DAY), chosen.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(context)).show()
                }, chosen.get(Calendar.YEAR), chosen.get(Calendar.MONTH), chosen.get(Calendar.DAY_OF_MONTH)).show()
            }, modifier = Modifier.fillMaxWidth()) { Text(if (reminder == 0L) "Set callback reminder" else dateLabel(reminder)) }
            if (reminder > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(completed, { completed = it }); Text("Follow-up completed", Modifier.weight(1f)); TextButton(onClick = { reminder = 0; completed = false }) { Text("Clear") }
                }
                Text("Notification timing is approximate. Due reminders also appear in Journal.", style = MaterialTheme.typography.bodySmall)
            }
            if (error) Text("Could not save. Try again.", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = {
        if (store.save(entry.copy(note = note.trim(), tags = tags.trim(), reminder = reminder, completed = completed))) {
            JournalReminderReceiver.refresh(context); onSaved(); onDismiss()
        } else error = true
    }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun CallerProfileEditor(number: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val store = remember { JournalStore(context) }
    val original = remember(number) { store.profile(number) }
    var label by rememberSaveable(number) { mutableStateOf(original.label) }
    var identityName by rememberSaveable(number) { mutableStateOf(original.identityName) }
    var note by rememberSaveable(number) { mutableStateOf(original.note) }
    var timeline by remember(number) { mutableStateOf<List<InsightCall>?>(null) }
    var timelineLoading by remember(number) { mutableStateOf(true) }
    var expanded by rememberSaveable(number) { mutableStateOf(false) }
    var visibleCount by rememberSaveable(number) { mutableIntStateOf(20) }
    LaunchedEffect(number, expanded) {
        if (expanded) {
            timelineLoading = true
            try { timeline = CallLogRepository(context).insightHistory(number = number) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { timeline = null }
            timelineLoading = false
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Caller profile") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(formatPhoneNumber(number))
            if (isDirectoryNumber(number)) {
                OutlinedTextField(identityName, { identityName = it.take(80) }, label = { Text("Remember caller name") }, supportingText = { Text("Your own identification, not a verified owner. Clear to forget.") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                PublicNumberSearch(number)
            }
            Text("Personal labels and notes appear before you answer, when your phone is unlocked.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(label, { label = it.take(60) }, label = { Text("Personal label") }, supportingText = { Text("Business, appointment, important…") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Persistent caller note") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) { Text(if (expanded) "Hide call timeline" else "View call timeline") }
            if (expanded) {
                if (timelineLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (timeline == null) Text("History unavailable")
                else timeline?.let { rows ->
                    Text("${rows.size} retained log entries", style = MaterialTheme.typography.titleMedium)
                    val incoming = rows.count { it.direction in listOf(Direction.ANSWERED,Direction.MISSED,Direction.REJECTED,Direction.BLOCKED) }
                    Text("$incoming incoming · ${rows.count { it.direction == Direction.OUTGOING }} outgoing", style = MaterialTheme.typography.bodySmall)
                    if (rows.isEmpty()) Text("No matching calls")
                    rows.take(visibleCount).forEach { c ->
                        HorizontalDivider()
                        Text("${c.direction.name.lowercase().replaceFirstChar { it.uppercase() }} · ${dateLabel(c.date)}${if (c.duration > 0) " · ${durationLabel(c.duration)}" else ""}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (rows.size > visibleCount) TextButton(onClick = { visibleCount += 20 }) { Text("Show more") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = {
        if (store.saveProfile(number, CallerProfile(label.trim(), note.trim(), if (isDirectoryNumber(number)) meaningfulCallerName(identityName, number).orEmpty() else original.identityName))) { onSaved(); onDismiss() }
        else Toast.makeText(context,"Could not save caller profile",Toast.LENGTH_SHORT).show()
    }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun JournalScreen(modifier: Modifier, onBack: () -> Unit, onCall: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { JournalStore(context) }
    var revision by remember { mutableIntStateOf(0) }
    val entries = remember(revision) { store.entries() }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var editing by remember { mutableStateOf<JournalEntry?>(null) }
    var deleting by remember { mutableStateOf<JournalEntry?>(null) }
    var profileNumber by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(30000) } }
    val due = entries.count { !it.completed && it.reminder in 1..now }
    val filtered = entries.filter { e ->
        (filter == "All" || (filter == "Due" && !e.completed && e.reminder in 1..now) || (filter == "Upcoming" && !e.completed && e.reminder > now) || (filter == "Done" && e.completed)) &&
            (query.isBlank() || listOf(e.name,e.number,e.note,e.tags).any { it.contains(query.trim(),true) })
    }.let { rows -> if (filter == "Due" || filter == "Upcoming") rows.sortedBy { it.reminder } else rows }
    editing?.let { JournalEditor(it, { editing = null }, { revision++ }) }
    profileNumber?.let { CallerProfileEditor(it, { profileNumber = null }, { revision++ }) }
    deleting?.let { entry -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete journal entry?") },
        text = { Text("The call log and caller profile will not be deleted.") }, confirmButton = { TextButton(onClick = {
            if (store.remove(entry.id)) { revision++; JournalReminderReceiver.refresh(context); deleting = null }
            else Toast.makeText(context,"Could not delete entry",Toast.LENGTH_SHORT).show()
        }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { IntelligenceHeader("Call Journal", "$due due · ${entries.size} saved entries", onBack) }
        item { OutlinedTextField(query, { query = it }, label = { Text("Search notes, tags or callers") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf("All","Due","Upcoming","Done").forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) }) } } }
        if (filtered.isEmpty()) item { Card(Modifier.fillMaxWidth()) { Text(if (entries.isEmpty()) "Add a note or reminder using Journal on any recent call." else "No matching entries.", Modifier.padding(18.dp)) } }
        items(filtered, key = { it.id }) { e ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(journalName(e), style = MaterialTheme.typography.titleMedium); Text(dateLabel(e.callDate), style = MaterialTheme.typography.bodySmall) }
                    IconButton(onClick = { onCall(e.number) }) { Icon(Icons.Default.Call,"Call back") }
                    IconButton(onClick = { editing = e }) { Icon(Icons.Default.Edit,"Edit journal entry") }
                }
                if (e.tags.isNotBlank()) Text(e.tags, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                if (e.note.isNotBlank()) Text(e.note)
                if (e.reminder > 0) { Text(if (e.completed) "Follow-up completed" else "${if (e.reminder <= now) "Due" else "Callback"} · ${dateLabel(e.reminder)}", color = if (!e.completed && e.reminder <= now) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!e.completed) TextButton(onClick = { if (store.save(e.copy(completed = true))) { revision++; JournalReminderReceiver.refresh(context) } }) { Text("Mark complete") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextButton(onClick = { profileNumber = e.number }) { Text("Caller profile") }; TextButton(onClick = { deleting = e }) { Text("Delete") } }
            } }
        }
    }
}

@Composable
private fun Metric(modifier: Modifier, label: String, value: String) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(13.dp)) { Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun AnalyticsScreen(modifier: Modifier, revision: Int, onBack: () -> Unit, onCall: (String) -> Unit) {
    val context = LocalContext.current
    var days by rememberSaveable { mutableIntStateOf(30) }
    var data by remember { mutableStateOf<CallAnalytics?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(days, revision) {
        loading = true; data = null
        try { data = CallLogRepository(context).insightHistory(days = days)?.let { analytics(it, days, System.currentTimeMillis()) } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { data = null }
        loading = false
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { IntelligenceHeader("Call Analytics", "Calculated on-device from retained Android history", onBack) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(7,30,90).forEach { n -> FilterChip(selected = days == n, onClick = { days = n }, label = { Text("$n days") }) } } }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (data == null) item { Text("Call history unavailable. Check the call-log permission and default phone role in Settings.") }
        data?.let { a ->
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Metric(Modifier.weight(1f), "Total log entries", a.total.toString()); Metric(Modifier.weight(1f), "Talk time", durationLabel(a.seconds)) } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Metric(Modifier.weight(1f), "Incoming", a.incoming.toString()); Metric(Modifier.weight(1f), "Outgoing", a.outgoing.toString()) } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Metric(Modifier.weight(1f), "Missed", a.missed.toString()); Metric(Modifier.weight(1f), "Blocked", a.blocked.toString()) } }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Daily activity", style = MaterialTheme.typography.titleLarge)
                Text("Incoming (blue) · Outgoing (cyan)", style = MaterialTheme.typography.bodySmall)
                ActivityBars(a.daily)
                Text("${a.daily.firstOrNull()?.date} — ${a.daily.lastOrNull()?.date}", style = MaterialTheme.typography.bodySmall)
            } } }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Call breakdown", style = MaterialTheme.typography.titleLarge)
                listOf("Answered incoming" to a.answered, "Outgoing" to a.outgoing, "Missed" to a.missed, "Rejected" to a.rejected, "Blocked" to a.blocked, "Other (including voicemail)" to a.other).forEach { (label,count) ->
                    Row { Text(label, Modifier.weight(1f)); Text(count.toString()) }
                    LinearProgressIndicator(progress = { if (a.total == 0) 0f else count.toFloat()/a.total }, modifier = Modifier.fillMaxWidth())
                }
                HorizontalDivider()
                Text("Average connected call: ${durationLabel(a.averageSeconds)}")
                Text("Longest connected call: ${durationLabel(a.longestSeconds)}")
                Text("Busiest hour: ${a.busyHour?.let { String.format(java.util.Locale.getDefault(), "%02d:00", it) } ?: "—"}")
            } } }
            item { Text("Most frequent numbers", style = MaterialTheme.typography.titleLarge) }
            if (a.top.isEmpty()) item { Text("No identifiable callers in this period.") }
            items(a.top, key = { it.key }) { c -> Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(c.name, style = MaterialTheme.typography.titleMedium); Text("${c.count} calls · ${formatPhoneNumber(c.number)}", style = MaterialTheme.typography.bodySmall) }
                IconButton(onClick = { onCall(c.number) }) { Icon(Icons.Default.Call,"Call ${c.name}") }
            } } }
        }
    }
}

@Composable
internal fun ActivityBars(days: List<DailyActivity>) {
    val max = (days.maxOfOrNull { it.incoming + it.outgoing } ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(if (days.size > 30) 1.dp else 3.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { d -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.Bottom) {
            if (d.outgoing > 0) Box(Modifier.fillMaxWidth().height((68f*d.outgoing/max).dp).background(MaterialTheme.colorScheme.tertiary))
            if (d.incoming > 0) Box(Modifier.fillMaxWidth().height((68f*d.incoming/max).dp).background(MaterialTheme.colorScheme.primary))
            if (d.outgoing + d.incoming == 0) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        } }
    }
}

@Composable
internal fun IncomingIntelligence(data: CallerContext?, loaded: Boolean, profile: CallerProfile, latestNote: String?, unlocked: Boolean) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("CALLER INTELLIGENCE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (unlocked && (profile.label.isNotBlank() || profile.note.isNotBlank() || !latestNote.isNullOrBlank())) {
                HorizontalDivider()
                if (profile.label.isNotBlank()) Text(profile.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                if (profile.note.isNotBlank()) Text(profile.note, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (!latestNote.isNullOrBlank()) Text("Last journal note: $latestNote", style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (!loaded) Text("Checking call history…") else if (data == null) Text("Call history unavailable") else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Metric(Modifier.weight(1f), "Prior · 7d", data.week.toString()); Metric(Modifier.weight(1f), "Prior · 30d", data.month.toString()); Metric(Modifier.weight(1f), "Today", data.today.toString())
                }
                if (data.hour >= 2 || data.today >= 5) Text(
                    if (data.hour >= 2) "Repeated caller · ${data.hour} prior calls in the last hour" else "Frequent caller · ${data.today} prior calls today",
                    color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge)
                Text(if (data.first == null) "No matching calls in retained history" else "First recorded: ${dateLabel(data.first)}", style = MaterialTheme.typography.bodySmall)
                Text("Last recorded: ${formatLastCall(data.last)}", style = MaterialTheme.typography.bodySmall)
                Text("7 days: ${data.answered} answered · ${data.missed} missed · ${data.rejected} declined · ${data.blocked} blocked", style = MaterialTheme.typography.bodySmall)
                if (data.short > 0) Text("${data.short} answered calls lasted 10 seconds or less", style = MaterialTheme.typography.bodySmall)
                if (data.outgoing > 0) Text("${data.outgoing} outgoing calls in retained history", style = MaterialTheme.typography.bodySmall)
                ActivityBars(data.daily)
                Text("Prior incoming calls by day · excludes this ringing call when not yet logged", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

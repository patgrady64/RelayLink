package com.pgdevhouse.callerlens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import com.pgdevhouse.callerlens.data.EditableContact
import com.pgdevhouse.callerlens.data.ContactEditorRepository
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pgdevhouse.callerlens.data.ContactsRepository
import com.pgdevhouse.callerlens.data.PhoneContact
import com.pgdevhouse.callerlens.data.formatPhoneNumber
import com.pgdevhouse.callerlens.messaging.smsDestination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import android.widget.Toast

@Composable
internal fun ContactsScreen(modifier: Modifier = Modifier, onCall: (String) -> Unit, onText: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = remember(context) { ContactsRepository(context) }
    var granted by remember { mutableStateOf(hasPermission(context, Manifest.permission.READ_CONTACTS)) }
    var revision by remember { mutableIntStateOf(0) }
    var contacts by remember { mutableStateOf(emptyList<PhoneContact>()) }
    var loading by remember { mutableStateOf(granted) }
    var failed by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var textContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        revision++
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasPermission(context, Manifest.permission.READ_CONTACTS)
                revision++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(context, granted) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { revision++ }
        }
        val registered = granted && runCatching {
            context.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
        }.isSuccess
        onDispose { if (registered) context.contentResolver.unregisterContentObserver(observer) }
    }
    LaunchedEffect(granted, revision) {
        if (!granted) {
            contacts = emptyList()
            selectedId = null
            loading = false
            failed = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        try {
            contacts = repository.contacts()
            if (selectedId != null && contacts.none { it.id == selectedId }) selectedId = null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            contacts = emptyList()
            selectedId = null
            granted = hasPermission(context, Manifest.permission.READ_CONTACTS)
            failed = granted
        } finally {
            loading = false
        }
    }
    val filtered = remember(contacts, query, favoritesOnly) {
        val term = query.trim()
        val digits = term.filter(Char::isDigit)
        contacts.filter { contact ->
            (!favoritesOnly || contact.favorite) && (term.isEmpty() || contact.name.contains(term, ignoreCase = true) ||
                contact.numbers.any { it.number.contains(term, ignoreCase = true) ||
                    (digits.isNotEmpty() && term.all { ch -> ch.isDigit() || ch in "+()- ." } &&
                        it.number.filter(Char::isDigit).contains(digits)) })
        }
    }
    if (creating) ContactEditor(null, { creating = false }, { revision++ })
    if (granted) contacts.firstOrNull { it.id == selectedId }?.let { contact ->
        ContactDetails(contact, onDismiss = { selectedId = null }, onCall = onCall, onText = onText, onChanged = { revision++ })
    }
    if (granted) contacts.firstOrNull { it.id == textContactId }?.let { contact ->
        val textableNumbers = contact.numbers.filter { smsDestination(it.number) != null }.distinctBy { smsDestination(it.number) }
        AlertDialog(
            onDismissRequest = { textContactId = null },
            title = { Text("Text ${contact.name}") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    textableNumbers.forEach { phone ->
                        ListItem(
                            modifier = Modifier.clickable {
                                textContactId = null
                                onText(phone.number)
                            },
                            headlineContent = { Text(formatPhoneNumber(phone.number)) },
                            supportingContent = { Text(phone.label) },
                            leadingContent = { Icon(Icons.Default.Message, null) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { textContactId = null }) { Text("Cancel") } }
        )
    }
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Contacts", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                Text(if (granted && !loading && !failed) "${contacts.size} saved contacts" else "Your phone's address book",
                    color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyMedium)
            }
            FilledTonalIconButton(onClick = { creating = true }) {
                Icon(Icons.Default.PersonAdd, "Add contact")
            }
        }
        if (!granted) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Contacts permission needed", style = MaterialTheme.typography.titleMedium)
                    Text("Allow DialSpace to read your saved contacts. Contacts stay on your device.")
                    Button(onClick = { permission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow contacts") }
                    TextButton(onClick = { openContactIntent(context, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }) { Text("Open app permissions") }
                }
            }
        } else {
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search name or number") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface,
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurface))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !favoritesOnly, onClick = { favoritesOnly = false }, label = { Text("All") }, colors = contactChipColors())
                FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = true }, label = { Text("Favorites") }, colors = contactChipColors())
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) {
                Text("Couldn't load contacts.", color = MaterialTheme.colorScheme.onBackground)
                Button(onClick = { revision++ }) { Text("Retry") }
            } else if (!loading && filtered.isEmpty()) {
                Text(when { query.isNotBlank() -> "No matching contacts"; favoritesOnly -> "No favorite contacts yet. Open a contact and tap its star."; else -> "No saved contacts yet. Tap + to add one." }, color = MaterialTheme.colorScheme.onBackground)
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(filtered, key = { it.id }) { contact ->
                    Card(Modifier.fillMaxWidth().clickable { selectedId = contact.id }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ContactAvatar(contact)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(contact.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (contact.favorite) Icon(Icons.Default.Star, "Favorite", Modifier.size(17.dp))
                                }
                                Text(when (contact.numbers.size) { 0 -> "No phone number"; 1 -> formatPhoneNumber(contact.numbers.first().number); else -> "${contact.numbers.size} phone numbers" }, style = MaterialTheme.typography.bodySmall)
                            }
                            val textableNumbers = contact.numbers.filter { smsDestination(it.number) != null }.distinctBy { smsDestination(it.number) }
                            if (textableNumbers.isNotEmpty()) FilledTonalIconButton(onClick = {
                                if (textableNumbers.size == 1) onText(textableNumbers.single().number)
                                else textContactId = contact.id
                            }) { Icon(Icons.Default.Message, "Text ${contact.name}") }
                            IconButton(enabled = contact.numbers.isNotEmpty(), onClick = {
                                if (contact.numbers.size == 1) onCall(contact.numbers.first().number) else selectedId = contact.id
                            }) { Icon(Icons.Default.Call, "Call ${contact.name}") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun contactChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surface,
    labelColor = MaterialTheme.colorScheme.onSurface,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
)

@Composable
private fun ContactAvatar(contact: PhoneContact) {
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(null, contact.photoUri) {
        value = null
        val uri = contact.photoUri ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }
    }
    Surface(Modifier.size(48.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Box(contentAlignment = Alignment.Center) {
            val image = photo
            if (image != null) Image(image, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
            else Text(contact.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ContactDetails(contact: PhoneContact, onDismiss: () -> Unit, onCall: (String) -> Unit, onText: (String) -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var favoriteBusy by remember { mutableStateOf(false) }
    val editorRepo = remember(context) { ContactEditorRepository(context) }
    var detailsRevision by remember(contact.id) { mutableIntStateOf(0) }
    var details by remember(contact.id) { mutableStateOf<List<EditableContact>?>(null) }
    var detailsFailed by remember(contact.id) { mutableStateOf(false) }
    LaunchedEffect(contact, detailsRevision) {
        detailsFailed = false
        try { details = editorRepo.load(contact) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { details = null; detailsFailed = true }
    }
    fun toggleFavorite() {
        favoriteBusy = true
        scope.launch {
            try { com.pgdevhouse.callerlens.data.ContactEditorRepository(context).setFavorite(contact,!contact.favorite); onChanged() }
            catch(e: CancellationException) { throw e }
            catch(_: Exception) { Toast.makeText(context,"Couldn't change favorite.",Toast.LENGTH_SHORT).show() }
            finally { favoriteBusy = false }
        }
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) toggleFavorite() }
    if (editing) { ContactEditor(contact,{editing=false},{detailsRevision++; onChanged()}); return }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { ContactAvatar(contact); Text(contact.name) } },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(enabled=!favoriteBusy,onClick={ if(hasPermission(context,Manifest.permission.WRITE_CONTACTS)) toggleFavorite() else writePermission.launch(Manifest.permission.WRITE_CONTACTS) }) { Icon(if(contact.favorite) Icons.Default.Star else Icons.Default.StarBorder, if(contact.favorite) "Remove favorite" else "Add favorite") }
                    Text(if(contact.favorite) "Favorite" else "Add to favorites")
                }
                if (contact.numbers.isEmpty()) Text("No phone number saved.")
                contact.numbers.forEach { phone ->
                    HorizontalDivider()
                    Text(phone.label, style = MaterialTheme.typography.labelMedium)
                    Text(formatPhoneNumber(phone.number), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onCall(phone.number) }) { Icon(Icons.Default.Call, null); Spacer(Modifier.width(6.dp)); Text("Call") }
                        OutlinedButton(enabled = smsDestination(phone.number) != null, onClick = { onDismiss(); onText(phone.number) }) { Icon(Icons.Default.Message, null); Spacer(Modifier.width(6.dp)); Text("Text") }
                    }
                }
                if (detailsFailed) {
                    Text("Couldn't load additional contact details.")
                    TextButton(onClick = { detailsRevision++ }) { Text("Retry") }
                } else if (details == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                val emails = details.orEmpty().flatMap { it.emails }.filter { it.value.isNotBlank() }.distinctBy { Triple(it.value, it.type, it.label) }
                val addresses = details.orEmpty().flatMap { it.addresses }.filter { it.value.isNotBlank() }.distinctBy { Triple(it.value, it.type, it.label) }
                val notes = details.orEmpty().flatMap { it.notes }.map { it.value }.filter { it.isNotBlank() }.distinct()
                if (emails.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Email addresses", style = MaterialTheme.typography.titleSmall)
                    emails.forEach { email ->
                        Text(Email.getTypeLabel(context.resources, email.type, email.label).toString(), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(email.value) }
                        TextButton(onClick = { openContactIntent(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email.value, null))) }) { Text("Send email") }
                    }
                }
                if (addresses.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Postal addresses", style = MaterialTheme.typography.titleSmall)
                    addresses.forEach { address ->
                        Text(StructuredPostal.getTypeLabel(context.resources, address.type, address.label).toString(), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(address.value) }
                    }
                }
                if (notes.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Personal notes", style = MaterialTheme.typography.titleSmall)
                    notes.forEach { note -> SelectionContainer { Text(note) } }
                }
                TextButton(onClick = { openContactIntent(context, Intent(Intent.ACTION_VIEW, contact.uri)) }) { Text("Open full contact") }
                TextButton(onClick = { editing = true }) { Text("Edit contact") }
                HorizontalDivider()
                ContactHistory(contact)
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

internal fun openContactIntent(context: Context, intent: Intent) {
    try { context.startActivity(intent) }
    catch (_: ActivityNotFoundException) { Toast.makeText(context, "No compatible app is available.", Toast.LENGTH_LONG).show() }
    catch (_: SecurityException) { Toast.makeText(context, "Android did not allow this action.", Toast.LENGTH_LONG).show() }
}

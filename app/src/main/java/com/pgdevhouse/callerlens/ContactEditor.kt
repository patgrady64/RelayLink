package com.pgdevhouse.callerlens

import android.Manifest
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ContactEditor(contact: PhoneContact?, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { ContactEditorRepository(context) }
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(hasPermission(context,Manifest.permission.WRITE_CONTACTS)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var sources by remember(contact) { mutableStateOf<List<EditableContact>?>(null) }
    var selected by remember(contact) { mutableStateOf<EditableContact?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(contact,granted) {
        if (granted) try {
            sources = if (contact == null) listOf(EditableContact(null,"Device",null,"",emptyList())) else repo.load(contact)
            selected = sources?.singleOrNull()
            if (sources?.isEmpty() == true) error = "No editable source found."
        } catch(e: CancellationException) { throw e } catch (_: Exception) { error = "Couldn't read contact data." }
    }
    val current = selected
    if (current == null) AlertDialog(onDismissRequest = onDismiss,title = { Text(if (contact == null) "New contact" else "Edit contact") },text = {
        Column {
            if (!granted) { Text("Allow DialSpace to save changes to Android contacts."); Button(onClick = { permission.launch(Manifest.permission.WRITE_CONTACTS) }) { Text("Allow editing") } }
            else if (error != null) Text(error!!)
            else if (sources == null) CircularProgressIndicator()
            else { Text("Choose the contact source to edit. Other linked accounts are unchanged."); sources!!.forEach { source -> TextButton(onClick = { selected = source }) { Text("${source.account} · ${source.name.ifBlank { "Unnamed" }} · ${source.phones.size} numbers") } } }
        }
    },confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
    else key(current.rawId) {
        var name by remember { mutableStateOf(current.name) }
        var phones by remember { mutableStateOf(current.phones.ifEmpty { listOf(EditablePhone()) }) }
        var emails by remember { mutableStateOf(current.emails.ifEmpty { listOf(EditableContactField()) }) }
        var addresses by remember { mutableStateOf(current.addresses.ifEmpty { listOf(EditableContactField()) }) }
        var notes by remember { mutableStateOf(current.notes.ifEmpty { listOf(EditableContactField()) }) }
        AlertDialog(onDismissRequest = { if (!saving) onDismiss() },title = { Text(if (contact == null) "New device contact" else "Edit contact") },text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Save to: ${current.account}",style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name,{name = it},label={Text("Display name")},singleLine=true,enabled=!saving,modifier=Modifier.fillMaxWidth())
                phones.forEachIndexed { index,phone ->
                    OutlinedTextField(phone.number,{ v -> phones=phones.mapIndexed { i,p -> if(i==index) p.copy(number=v) else p } },label={Text("Phone ${index+1}")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true,enabled=!saving,modifier=Modifier.fillMaxWidth())
                    listOf(Phone.TYPE_MOBILE to "Mobile",Phone.TYPE_HOME to "Home",Phone.TYPE_WORK to "Work",Phone.TYPE_OTHER to "Other").chunked(2).forEach { types ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            types.forEach { (type,label) ->
                                FilterChip(selected=phone.type==type,onClick={phones=phones.mapIndexed { i,p -> if(i==index) p.copy(type=type,label=null) else p }},label={Text(label)},enabled=!saving)
                            }
                        }
                    }
                    if (phone.type == Phone.TYPE_CUSTOM) Text("Custom label: ${phone.label.orEmpty()}")
                    TextButton(enabled=!saving,onClick={phones=phones.filterIndexed { i,_ -> i!=index }}) {Text("Remove number")}
                }
                TextButton(enabled=!saving,onClick={phones=phones+EditablePhone()}) {Text("Add phone number")}
                HorizontalDivider()
                ContactFieldSection("Email addresses", "Email", emails, { emails = it }, saving,
                    types = listOf(Email.TYPE_HOME to "Home", Email.TYPE_WORK to "Work", Email.TYPE_OTHER to "Other"),
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
                HorizontalDivider()
                ContactFieldSection("Postal addresses", "Address", addresses, { addresses = it }, saving,
                    types = listOf(StructuredPostal.TYPE_HOME to "Home", StructuredPostal.TYPE_WORK to "Work", StructuredPostal.TYPE_OTHER to "Other"),
                    multiline = true)
                HorizontalDivider()
                ContactFieldSection("Personal notes", "Note", notes, { notes = it }, saving, multiline = true)
                Text("Notes are stored in Android contacts and may sync with the selected account.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                if(saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },confirmButton={TextButton(enabled=!saving&&hasContactContent(name,phones.map { it.number },emails,addresses,notes),onClick={
            saving=true; error=null
            scope.launch { try { repo.save(current,name,phones,emails,addresses,notes); onSaved(); onDismiss() } catch(e: CancellationException){throw e} catch(_:Exception){error="Could not save changes. This account may be read-only."} finally {saving=false} }
        }){Text("Save")}},dismissButton={TextButton(enabled=!saving,onClick=onDismiss){Text("Cancel")}})
    }
}

@Composable
private fun ContactFieldSection(
    title: String, fieldName: String, fields: List<EditableContactField>,
    onChange: (List<EditableContactField>) -> Unit, saving: Boolean,
    types: List<Pair<Int, String>> = emptyList(), multiline: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    fields.forEachIndexed { index, field ->
        fun replace(next: EditableContactField) = onChange(fields.mapIndexed { i, value -> if (i == index) next else value })
        OutlinedTextField(value = field.value, onValueChange = { replace(field.copy(value = it)) },
            label = { Text("$fieldName ${index + 1}") }, enabled = !saving,
            singleLine = !multiline, minLines = if (multiline) 3 else 1,
            maxLines = if (multiline) 8 else 1, keyboardOptions = keyboard,
            modifier = Modifier.fillMaxWidth())
        types.chunked(2).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { (type, label) ->
                    FilterChip(selected = field.type == type, onClick = { replace(field.copy(type = type, label = null)) },
                        label = { Text(label) }, enabled = !saving)
                }
            }
        }
        if (types.isNotEmpty() && types.none { it.first == field.type })
            Text(field.label ?: "Existing label", style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !saving, onClick = { onChange(fields.filterIndexed { i, _ -> i != index }) }) {
            Text("Remove ${fieldName.lowercase()}")
        }
    }
    TextButton(enabled = !saving, onClick = { onChange(fields + EditableContactField()) }) {
        Text("Add ${fieldName.lowercase()}")
    }
}

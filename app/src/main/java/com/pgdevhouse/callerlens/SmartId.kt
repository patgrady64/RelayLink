package com.pgdevhouse.callerlens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pgdevhouse.callerlens.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun localContactName(context: Context, number: String): String? = withContext(Dispatchers.IO) {
    if (!isDirectoryNumber(number)) return@withContext null
    try {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val names = linkedSetOf<String>()
            while (cursor.moveToNext()) meaningfulCallerName(cursor.getString(0), number)?.let { names.add(it) }
            names.singleOrNull() // Ambiguous contacts must not be guessed.
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

@Composable
internal fun PublicNumberSearch(number: String, modifier: Modifier = Modifier) {
    if (!isDirectoryNumber(number)) return
    var confirm by remember(number) { mutableStateOf(false) }
    TextButton(onClick = { confirm = true }, modifier = modifier) { Text("Look up caller on web") }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Deep Lookup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(formatPhoneNumber(number), style = MaterialTheme.typography.titleMedium)
                DeepLookupResults(number)
                CallerWebSearchOptions(number)
                Text("If you recognize a public business, you can save its name in Caller profile.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { confirm = false }) { Text("Close") } })
}

private fun openCallerSearch(context: Context, baseUrl: String, query: String) {
    val uri = Uri.parse(baseUrl).buildUpon().appendQueryParameter("q", query).build()
    try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    catch (_: Exception) { Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show() }
}

@Composable
private fun CallerWebSearchOptions(number: String) {
    val context = LocalContext.current
    val queries = callerSearchQueries(number, java.util.Locale.getDefault().country) ?: return
    val google = "https://www.google.com/search"
    Text("Search online", style = MaterialTheme.typography.titleMedium)
    Text("Choose a source. Your browser opens the search using this number; results are not verified by DialSpace.", style = MaterialTheme.typography.bodySmall)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchSourceMenu("Web search", "Google, Bing, DuckDuckGo", listOf(
                SearchChoice("Google", google, queries.broad),
                SearchChoice("Bing", "https://www.bing.com/search", queries.broad),
                SearchChoice("DuckDuckGo", "https://duckduckgo.com/", queries.broad),
                SearchChoice("Alternate number formats", google, queries.exactFormats)
            ))
            HorizontalDivider()
            SearchSourceMenu("Business listings", "Maps and public business results", listOf(
                SearchChoice("Google Maps", "https://maps.google.com/maps", queries.broad)
            ))
            HorizontalDivider()
            SearchSourceMenu("Spam & caller reports", "Community reports and directories", listOf(
                SearchChoice("Search spam reports", google, queries.spamReports),
                SearchChoice("800notes", google, "site:800notes.com ${queries.broad}"),
                SearchChoice("Tellows", google, "site:tellows.com ${queries.broad}"),
                SearchChoice("WhoCallsMe", google, "site:whocallsme.com ${queries.broad}"),
                SearchChoice("YouMail Directory", google, "site:directory.youmail.com ${queries.broad}")
            ))
        }
    }

}

private data class SearchChoice(val label: String, val url: String, val query: String)

@Composable
private fun SearchSourceMenu(title: String, subtitle: String, choices: List<SearchChoice>) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        TextButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose $title source")
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice -> DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                expanded = false; openCallerSearch(context, choice.url, choice.query)
            }) }
        }
    }
}

@Composable
internal fun RecentCallerLookupDialog(number: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    if (!isDirectoryNumber(number)) return
    val context = LocalContext.current
    val store = remember(context) { JournalStore(context) }
    var name by rememberSaveable(number) { mutableStateOf(store.profile(number).identityName) }
    val validName = meaningfulCallerName(name, number)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deep Lookup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatPhoneNumber(number), style = MaterialTheme.typography.titleMedium)
                DeepLookupResults(number)
                CallerWebSearchOptions(number)
                Text("If you recognize a business, return here and enter its name. The name will be remembered locally for future calls.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = name, onValueChange = { name = it.take(80) },
                    label = { Text("Caller name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Your own identification, not a verified owner.") })
            }
        },
        confirmButton = {
            TextButton(enabled = validName != null, onClick = {
                val saved = meaningfulCallerName(name, number)
                if (saved != null) {
                    if (store.saveProfile(number, store.profile(number).copy(identityName = saved))) onSaved()
                    else Toast.makeText(context, "Could not save caller name", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Save name") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

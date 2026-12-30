package com.pgdevhouse.callerlens

import android.Manifest
import android.app.Activity
import android.widget.Toast
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.app.role.RoleManager
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pgdevhouse.callerlens.messaging.*
import com.pgdevhouse.callerlens.data.ContactsRepository
import com.pgdevhouse.callerlens.data.PhoneContact
import com.pgdevhouse.callerlens.data.ConversationDensity
import com.pgdevhouse.callerlens.ui.theme.LocalDialSpaceAppearance
import com.pgdevhouse.callerlens.ui.theme.messageBodyStyle
import com.pgdevhouse.callerlens.ui.theme.outgoingBubbleColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

internal data class MessageRequest(val sequence: Int = 0, val address: String = "", val body: String = "", val thread: Long = -1, val showSpam: Boolean = false, val openDirectConversation: Boolean = false, val compose: Boolean = false, val recovery: Boolean = false)

@Composable
internal fun MessagesScreen(modifier: Modifier = Modifier, request: MessageRequest, onCall: (String) -> Unit, onProtection: () -> Unit) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val appearance = LocalDialSpaceAppearance.current
    val compact = appearance.density == ConversationDensity.COMPACT
    val bubbleColors = outgoingBubbleColors()
    val repository = remember(context) { SmsRepository(context) }
    val scope = rememberCoroutineScope()
    val drafts = remember(context) { MessageDrafts(context) }
    val protectionStore = remember(context) { ProtectionStore(context) }
    val protectionRevision by ProtectionStore.revision.collectAsState()
    val protection = remember(protectionRevision) { protectionStore.snapshot() }
    var protectSender by rememberSaveable { mutableStateOf<String?>(null) }
    val conversationPreferences = remember(context) { ConversationPreferences(context) }
    var preferences by remember { mutableStateOf(conversationPreferences.all()) }
    var inboxFilter by rememberSaveable { mutableStateOf(InboxFilter.ALL.name) }
    var searchMode by rememberSaveable { mutableStateOf(MessageSearchFilter.ALL.name) }
    var selectedThreads by remember { mutableStateOf(emptySet<Long>()) }
    var deleteThreads by remember { mutableStateOf(emptySet<Long>()) }
    var threadSearchOpen by rememberSaveable { mutableStateOf(false) }
    var threadQuery by rememberSaveable { mutableStateOf("") }
    var jumpTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var highlightedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var jumpRequest by rememberSaveable { mutableIntStateOf(0) }
    var sharedMedia by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember { mutableStateOf<List<SmsRow>?>(null) }
    var deleteThread by remember { mutableStateOf<Long?>(null) }
    var managementBusy by remember { mutableStateOf(false) }
    var messageInfo by remember { mutableStateOf<SmsRow?>(null) }
    var actionMessage by remember { mutableStateOf<SmsRow?>(null) }
    var inboxMenu by remember { mutableStateOf(false) }
    var conversationMenu by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current
    var diagnostics by remember { mutableStateOf(false) }
    var lab by remember { mutableStateOf(false) }
    if (lab && messagingLabAvailable(context)) { MessagingLab(onClose = { lab = false }); return }
    var role by remember { mutableStateOf(holdsSmsRole(context)) }
    var ready by remember { mutableStateOf(smsReady(context)) }
    var revision by remember { mutableIntStateOf(0) }
    var contactRevision by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf(emptyList<SmsRow>()) }
    var contacts by remember { mutableStateOf(emptyList<PhoneContact>()) }
    var thread by rememberSaveable { mutableStateOf(-1L) }
    var composing by rememberSaveable { mutableStateOf(false) }
    // A direct conversation can have no provider thread ID until a message exists.
    // It is still a conversation, not the editable-recipient New message screen.
    var fixedRecipient by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var handledRequest by rememberSaveable { mutableIntStateOf(0) }
    // A shortcut can reach this screen before the first SMS/MMS query completes.
    var pendingDirectAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var loadedRevision by remember { mutableIntStateOf(-1) }
    var error by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var attachments by remember { mutableStateOf(emptyList<MmsPart>()) }
    var preparing by remember { mutableStateOf(false) }
    var expandedImages by remember { mutableStateOf(emptyList<MmsPart>()) }
    var expandedIndex by remember { mutableIntStateOf(0) }
    var recoveryOpen by rememberSaveable { mutableStateOf(false) }
    var issues by remember { mutableStateOf(emptyList<PendingMms>()) }
    var groupSettings by remember { mutableStateOf(false) }
    var groupDetails by remember { mutableStateOf(false) }
    var nativeHistoryUnavailable by remember { mutableStateOf(false) }
    var pendingSave by rememberSaveable { mutableStateOf<String?>(null) }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val export = pendingSave
        pendingSave = null
        val uri = result.data?.data
        if (export != null && result.resultCode == Activity.RESULT_OK && uri != null) {
            managementBusy = true; error = null
            scope.launch {
                try {
                    saveMessageAttachment(context, export, uri)
                    info = "Photo saved to your selected location."
                    Toast.makeText(context, "Photo saved", Toast.LENGTH_SHORT).show()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error = e.message ?: "Could not save photo to the selected location."
                    Toast.makeText(context, "Photo could not be saved", Toast.LENGTH_LONG).show()
                } finally {
                    discardAttachmentSave(context, export)
                    managementBusy = false
                }
            }
        } else if (export != null) {
            discardAttachmentSave(context, export)
            if (result.resultCode == Activity.RESULT_OK) {
                error = "The file picker did not return a writable location."
                Toast.makeText(context, "No writable location selected", Toast.LENGTH_LONG).show()
            }
        } else if (result.resultCode == Activity.RESULT_OK) {
            error = "The staged photo is no longer available. Open it and try saving again."
            Toast.makeText(context, "Open the photo and try saving again", Toast.LENGTH_LONG).show()
        }
    }
    fun startSave(part: MmsPart) {
        if (pendingSave != null || managementBusy || sending || preparing) return
        managementBusy = true; error = null; info = null
        scope.launch {
            try {
                val save = prepareAttachmentSave(context, part)
                pendingSave = save.id
                savePicker.launch(attachmentSaveIntent(save))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                pendingSave?.let { discardAttachmentSave(context, it) }
                pendingSave = null; error = e.message ?: "Unable to open the file picker."
                Toast.makeText(context, "Unable to open the file picker", Toast.LENGTH_LONG).show()
            } finally { managementBusy = false }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && smsReady(context)) {
            preparing = true; error = null
            scope.launch {
                try {
                    require(attachments.size + uris.size <= 4) { "Attach at most four pictures." }
                    val budget = ((MMS_MAX_BYTES - 8_000 - body.toByteArray().size - attachments.sumOf { it.bytes.size }) / uris.size).coerceAtMost(245_000)
                    val prepared = uris.map { prepareMmsPhoto(context, it, budget) }
                    attachments = attachments + prepared
                }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Could not prepare photos." }
                finally { preparing = false }
            }
        }
    }
    var warning by remember { mutableStateOf(false) }
    fun refreshAccess() {
        role = holdsSmsRole(context); ready = smsReady(context); revision++
        preferences = conversationPreferences.all()
        if (!ready) { rows = emptyList(); thread = -1L; attachments = emptyList(); expandedImages = emptyList(); pendingDelete = null; actionMessage = null; messageInfo = null; selectedKeys = emptySet(); deleteThread = null; selectedThreads = emptySet(); deleteThreads = emptySet(); sharedMedia = false; groupDetails = false; threadSearchOpen = false; threadQuery = ""; highlightedKey = null; jumpTarget = null }
    }
    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshAccess() }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshAccess() }
    val contactPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactRevision++ }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) { refreshAccess(); contactRevision++ } }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(ready) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refreshAccess() }
        }
        if (ready) runCatching {
            context.contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer)
            context.contentResolver.registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer)
        }
        // Recipient metadata can arrive after the MMS row. Also listen for
        // combined telephony-provider changes so the same thread can resolve.
        if (ready) runCatching {
            context.contentResolver.registerContentObserver(Uri.parse("content://mms-sms"), true, observer)
        }
        onDispose { runCatching { context.contentResolver.unregisterContentObserver(observer) } }
    }
    LaunchedEffect(ready, revision) {
        if (!ready) { rows = emptyList(); loadedRevision = -1; loading = false; loadError = false; return@LaunchedEffect }
        val requestedRevision = revision
        loading = true; loadError = false
        try { rows = repository.rows(); nativeHistoryUnavailable = repository.nativeHistoryUnavailable; loadedRevision = requestedRevision }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (!smsReady(context)) rows = emptyList()
            loadedRevision = -1; loadError = true
        }
        finally { loading = false }
    }
    LaunchedEffect(ready, loadedRevision, recoveryOpen) {
        if (!ready) { issues = emptyList(); return@LaunchedEffect }
        val visible = rows.mapNotNull { it.mediaKey?.takeIf { k -> k.startsWith("in:") }?.removePrefix("in:") }.toSet()
        do {
            issues = withContext(Dispatchers.IO) { pendingMms(context, visible) }
            if (!recoveryOpen && issues.none { it.busy }) break
            delay(3000)
        } while (true)
    }
    LaunchedEffect(contactRevision) {
        if (hasPermission(context, Manifest.permission.READ_CONTACTS)) {
            try { contacts = ContactsRepository(context).contacts() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { contacts = emptyList() }
        } else contacts = emptyList()
    }
    LaunchedEffect(request.sequence, ready) {
        if (request.sequence == 0 || request.sequence == handledRequest) return@LaunchedEffect
        handledRequest = request.sequence
        drafts.put(thread, body)
        pendingDirectAddress = null
        fixedRecipient = false
        info = null
        error = null; attachments = emptyList(); expandedImages = emptyList(); selectedKeys = emptySet(); selectedThreads = emptySet(); threadSearchOpen = false; threadQuery = ""; highlightedKey = null; jumpTarget = null
        recoveryOpen = request.recovery
        if (request.recovery) {
            thread = -1; composing = false; address = ""; body = ""
        } else if (request.showSpam) {
            thread = -1; composing = false; address = ""; body = ""
            inboxFilter = InboxFilter.SPAM.name; query = ""; searchMode = MessageSearchFilter.ALL.name
        } else if (request.thread > 0 && ready) {
            thread = request.thread; composing = false; address = request.address; body = mergeConversationDraft(drafts.get(thread), request.body); selectedKeys = emptySet()
            drafts.put(thread, body)
        } else if (request.openDirectConversation && smsDestination(request.address) != null) {
            thread = -1
            composing = false
            fixedRecipient = true
            address = requireNotNull(smsDestination(request.address))
            body = request.body
            pendingDirectAddress = address
        } else if (request.address.isNotBlank() || request.body.isNotBlank() || request.compose) {
            thread = -1; composing = true; address = request.address; body = request.body
            pendingDirectAddress = smsDestination(request.address)
        }
    }
    // A saved Messages tab may still hold the old composer for one composition.
    // Never render it while a fresh fixed-recipient request is being applied.
    if (request.openDirectConversation && request.sequence > 0 && request.sequence != handledRequest) {
        Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(request.address, style = MaterialTheme.typography.titleLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val directNumberKey = remember(context, rows, ready) { directConversationNumberKey(context) }
    val threads = remember(rows, directNumberKey) { conversations(rows, directNumberKey) }
    val historyReady = ready && loadedRevision == revision && !loadError
    val directHistory = remember(threads, rows, address, historyReady, directNumberKey) {
        if (historyReady) existingDirectConversation(threads, rows, address, directNumberKey)
        else null
    }
    val inConversation = thread > 0 || fixedRecipient
    val inInbox = !inConversation && !composing
    val resolvingShortcut = ready && ((composing && pendingDirectAddress != null) ||
        (fixedRecipient && thread <= 0 && (!historyReady || pendingDirectAddress != null || directHistory != null)))
    val spamReasons = remember(threads, protection) {
        threads.mapNotNull { item -> protection.review(item.threadId, item.address)?.let { item.threadId to it } }.toMap()
    }
    val contactAccess = hasPermission(context, Manifest.permission.READ_CONTACTS)
    var contactNames by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    val lookupAddresses = remember(threads, rows, address) { (threads.flatMap { mmsRecipients(it.address) ?: listOf(it.address) } + rows.map { it.sender } + (mmsRecipients(address) ?: listOf(address))).filter { it.isNotBlank() }.distinct().sorted() }
    DisposableEffect(contactAccess) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { contactRevision++ }
        }
        if (contactAccess) runCatching {
            context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
            // Phone edits may be reported through the Data URI rather than Contacts.
            context.contentResolver.registerContentObserver(ContactsContract.Data.CONTENT_URI, true, observer)
        }
        onDispose {
            // Also removes any first registration if the second registration failed.
            if (contactAccess) runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
    }
    // Typing a new number and marking a message read must not repeat every phone lookup.
    val nameCache = remember(contactRevision, contactAccess) { mutableMapOf<String, String?>() }
    LaunchedEffect(lookupAddresses, contactRevision, contactAccess) {
        if (!contactAccess) { contactNames = emptyMap(); return@LaunchedEffect }
        val missing = lookupAddresses.filterNot { nameCache.containsKey(it) }
        val resolved = withContext(Dispatchers.IO) {
            missing.associateWith { ensureActive(); messageContactName(context, it) }
        }
        nameCache.putAll(resolved)
        nameCache.keys.retainAll(lookupAddresses.toSet())
        contactNames = nameCache.toMap()
    }
    fun name(number: String) = messageSenderLabel(number, if (contactAccess) contactNames[number] else null)
    fun conversationName(number: String): String {
        val people = mmsRecipients(number)
        return if (people != null && people.size > 1) people.joinToString(", ") { name(it) } else if (number.isBlank()) "Conversation" else name(number)
    }
    fun settings(id: Long) = preferences[id] ?: ConversationSettings()
    fun updatePreferences(ids: Set<Long>, change: (ConversationSettings) -> ConversationSettings) {
        if (ids.isEmpty()) return
        synchronized(MessageNotificationGate.lock) {
            conversationPreferences.update(ids, change)
            preferences = conversationPreferences.all()
            ids.filter { settings(it).muted || settings(it).hidePreview }.forEach { context.getSystemService(NotificationManager::class.java).cancel(1000 + (it % 100000).toInt()) }
        }
    }
    fun clearThreadSearch() { threadSearchOpen = false; threadQuery = ""; highlightedKey = null; jumpTarget = null }
    fun jumpTo(message: SmsRow) { jumpTarget = message.stableKey; highlightedKey = message.stableKey; jumpRequest++ }
    val current = threads.firstOrNull { it.threadId == thread }
    val destination = if (thread > 0) current?.address.orEmpty() else address
    LaunchedEffect(current?.address, thread) { if (thread > 0 && current != null) address = current.address }
    val messages = remember(rows, thread) {
        // A negative ID is an empty conversation, not the provider's orphan rows.
        if (thread > 0) rows.filter { it.threadId == thread && it.type != 3 }.sortedWith(compareBy<SmsRow> { it.date }.thenBy { it.id })
        else emptyList()
    }
    LaunchedEffect(thread, ready, messages.count { it.incoming && !it.read }) {
        if (ready && thread > 0 && messages.any { it.incoming && !it.read }) {
            try { repository.markRead(thread); context.getSystemService(NotificationManager::class.java).cancel(1000 + (thread % 100000).toInt()) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Reading remains possible. */ }
        }
    }
    fun leaveConversation() { drafts.put(thread, body); pendingDirectAddress = null; fixedRecipient = false; thread = -1; composing = false; address = ""; body = ""; error = null; attachments = emptyList(); expandedImages = emptyList(); selectedKeys = emptySet(); selectedThreads = emptySet(); threadSearchOpen = false; threadQuery = ""; highlightedKey = null; jumpTarget = null; info = null }
    fun openConversation(item: SmsConversation, message: SmsRow? = null, search: String = "") {
        drafts.put(thread, body)
        pendingDirectAddress = null
        fixedRecipient = false
        thread = item.threadId
        address = item.address
        body = drafts.get(thread)
        composing = false
        error = null
        attachments = emptyList()
        expandedImages = emptyList()
        selectedKeys = emptySet()
        selectedThreads = emptySet()
        clearThreadSearch()
        info = null
        if (message != null) {
            threadQuery = search
            threadSearchOpen = search.isNotBlank()
            jumpTo(message)
        }
    }
    // Unlike opening from the inbox, keep any text or media already composed
    // (including a body supplied by an Android SENDTO intent).
    fun openExistingDirect(item: SmsConversation) {
        val typed = body
        pendingDirectAddress = null
        thread = item.threadId
        address = item.address
        body = mergeConversationDraft(drafts.get(thread), typed)
        drafts.put(thread, body)
        composing = false
        error = null
        selectedKeys = emptySet()
        selectedThreads = emptySet()
        clearThreadSearch()
        focusManager.clearFocus()
    }
    LaunchedEffect(pendingDirectAddress, historyReady, directHistory, composing, fixedRecipient, thread, sending, preparing, managementBusy) {
        if (!historyReady || sending || preparing || managementBusy) return@LaunchedEffect
        if (fixedRecipient && thread <= 0) {
            // Reuse the exact existing thread if present. Otherwise stay on the
            // same fixed-recipient screen, with no messages and no fake thread.
            // If a first incoming message arrives later, attach its real thread.
            if (directHistory != null) openExistingDirect(directHistory)
            else pendingDirectAddress = null
            return@LaunchedEffect
        }
        val target = pendingDirectAddress ?: return@LaunchedEffect
        if (!composing || smsDestination(address) != target) return@LaunchedEffect
        if (directHistory != null) openExistingDirect(directHistory)
        else pendingDirectAddress = null
    }
    // Some providers publish MMS recipient records just after the message
    // itself, without a separate notification. Retry briefly on unresolved
    // history only; cancel when leaving or resolving the conversation.
    var lookupAttempt by remember { mutableIntStateOf(0) }
    var lookupExhausted by remember(thread, destination, lookupAttempt) { mutableStateOf(false) }
    LaunchedEffect(fixedRecipient, thread, destination, ready, lookupAttempt) {
        if (!ready || (!fixedRecipient && thread <= 0)) return@LaunchedEffect
        for (wait in listOf(500L, 1500L, 3000L, 5000L)) {
            delay(wait)
            val unresolved = if (fixedRecipient && thread <= 0) {
                rows.any { it.threadId > 0 && it.mediaKey?.startsWith("mms:") == true && it.address.isBlank() }
            } else {
                mmsRecipients(destination) == null
            }
            if (!unresolved) return@LaunchedEffect
            if (ready && !loading && !sending && !preparing && !managementBusy) revision++
        }
        delay(1500L) // Let the last refresh land before reporting failure.
        lookupExhausted = true
    }
    fun updateRecipient(value: String) { pendingDirectAddress = null; address = value; error = null }
    fun updateBody(value: String) { body = value; drafts.put(thread, value) }
    fun runManagement(action: suspend () -> Unit) {
        if (managementBusy || sending || preparing) return
        managementBusy = true; error = null; info = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Message action failed. Refresh before trying again." }
            finally { managementBusy = false; revision++ }
        }
    }
    fun markThreadsRead(ids: Set<Long>) = runManagement {
        ids.forEach { id -> repository.markRead(id); context.getSystemService(NotificationManager::class.java).cancel(1000 + (id % 100000).toInt()) }
        selectedThreads = emptySet()
    }
    fun archiveThreads(ids: Set<Long>, archive: Boolean) {
        updatePreferences(ids) { it.copy(archived = archive) }
        selectedThreads = emptySet()
        info = if (archive) "Conversation(s) archived. Find them under Archived." else "Conversation(s) restored to the inbox."
    }
    fun requestDeleteThreads(ids: Set<Long>) {
        val target = rows.filter { it.threadId in ids }
        if (target.isEmpty() || target.any { !it.canDelete }) { error = "Wait for pending sends before deleting."; return }
        deleteThreads = ids
        pendingDelete = target
    }
    fun copyMessage(message: SmsRow) = runManagement {
        val text = if (message.mediaKey == null) message.body else withContext(Dispatchers.IO) {
            ConversationMms(context).parts(requireNotNull(message.mediaKey)).filter { it.mime == "text/plain" }.joinToString("\n") { it.bytes.toString(Charsets.UTF_8) }
        }
        if (text.isNotBlank()) context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message text", text))
        else info = "This message has no text."
    }
    fun prepareForward(message: SmsRow, retry: Boolean = false) = runManagement {
        val parts = if (message.mediaKey == null) emptyList() else withContext(Dispatchers.IO) { ConversationMms(context).parts(requireNotNull(message.mediaKey)) }
        val media = parts.filter { it.mime != "text/plain" }
        require(media.size <= 4 && media.all { it.mime.startsWith("image/") && mmsMediaAllowed(it.mime) }) { "Only up to four supported photos can be forwarded or retried." }
        val text = if (message.mediaKey == null) message.body else parts.filter { it.mime == "text/plain" }.joinToString("\n") { it.bytes.toString(Charsets.UTF_8) }
        require(text.isNotBlank() || media.isNotEmpty()) { "No supported message content." }
        require(media.sumOf { it.bytes.size.toLong() } + text.toByteArray().size <= MMS_MAX_BYTES || media.isEmpty()) { "This attachment is too large to resend. Save it and attach it again to compress it." }
        drafts.put(thread, body)
        thread = -1; fixedRecipient = false; composing = true; pendingDirectAddress = if (retry) smsDestination(message.address) else null; address = if (retry) message.address else ""; body = text; attachments = media; selectedKeys = emptySet(); clearThreadSearch()
        info = if (retry) "Review and tap Send to retry. The original failed message remains in history." else "Choose a recipient, then tap Send to forward."
    }
    fun openExternal() {
        if (destination.isNotBlank() && smsDestination(destination) == null) { error = "Enter one valid phone number."; return }
        if (!externalSms(context, destination, body)) error = "No other default messaging app is available. Change the default SMS app in Android settings."
    }
    fun send() {
        if (managementBusy || sending || preparing || resolvingShortcut || !historyReady || (body.isBlank() && attachments.isEmpty())) return
        if (!smsReady(context)) { error = "Native SMS is not enabled. Use your current messaging app."; return }
        val people = mmsRecipients(destination) ?: run { error = "Enter valid recipient numbers, separated by commas."; return }
        val sub = defaultMmsSubscription()
        val recipients = people.distinctBy { groupKey(context, it, sub) }
        sending = true; error = null
        val text = body
        val number = recipients.joinToString(", ")
        val photos = attachments
        val sourceThread = thread
        val verifiedThread = if (sourceThread > 0) sourceThread else directHistory?.threadId ?: -1L
        scope.launch {
            try {
                if (verifiedThread > 0) check(withContext(Dispatchers.IO) { Telephony.Threads.getOrCreateThreadId(context, recipients.toSet()) } == verifiedThread) { "Recipient set no longer matches this conversation. Start a new message to confirm recipients." }
                thread = if (photos.isEmpty() && recipients.size == 1) repository.send(recipients.single(), text)
                else sendTestMms(context, recipients, text, photos, conversation = true)
                address = number; composing = false; clearThreadSearch(); if (sourceThread > 0) drafts.put(sourceThread, ""); body = drafts.get(thread); attachments = emptyList(); info = null; revision++
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Could not submit message. Review conversation status before retrying."; revision++ }
            finally { sending = false }
        }
    }
    BackHandler(enabled = ((inConversation || composing) || selectedThreads.isNotEmpty()) && !sending && !preparing && !managementBusy) {
        when {
            selectedKeys.isNotEmpty() -> selectedKeys = emptySet()
            selectedThreads.isNotEmpty() -> selectedThreads = emptySet()
            threadSearchOpen -> clearThreadSearch()
            else -> leaveConversation()
        }
    }
    if (diagnostics && nativeSmsBuild(context)) ReceptionDiagnosticsDialog(onClose = { diagnostics = false; refreshAccess() })
    pendingDelete?.let { target ->
        val wholeThreads = deleteThreads + listOfNotNull(deleteThread)
        AlertDialog(onDismissRequest = { pendingDelete = null; deleteThread = null; deleteThreads = emptySet() },
            title = { Text(if (wholeThreads.size > 1) "Delete ${wholeThreads.size} conversations?" else if (wholeThreads.size == 1) "Delete conversation?" else "Delete ${target.size} message${if (target.size == 1) "" else "s"}?") },
            text = { Text("This permanently removes the selected messages from this device. It does not remove copies from recipients’ phones. Pending sends must finish first.") },
            confirmButton = { TextButton(onClick = {
                pendingDelete = null; deleteThread = null; deleteThreads = emptySet()
                runManagement {
                    repository.deleteMessages(target)
                    // New messages may have arrived after confirmation. Do not clear
                    // their organization settings or drafts if the thread still exists.
                    val remaining = if (wholeThreads.isEmpty()) emptySet() else repository.rows().map { it.threadId }.toSet()
                    wholeThreads.filterNot { it in remaining }.forEach { id ->
                        drafts.put(id, ""); conversationPreferences.clear(id)
                        if (thread == id) { body = ""; leaveConversation() }
                    }
                    preferences = conversationPreferences.all()
                    selectedKeys = emptySet(); selectedThreads = emptySet(); info = "Messages deleted."
                }
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null; deleteThread = null; deleteThreads = emptySet() }) { Text("Cancel") } })
    }
    messageInfo?.let { msg ->
        AlertDialog(onDismissRequest = { messageInfo = null }, title = { Text("Message details") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${if (msg.incoming) "From" else "To"}: ${if (msg.incoming) name(msg.sender) else conversationName(msg.address)}")
                Text(if (msg.incoming) msg.sender else msg.address)
                Text("${if (msg.mediaKey == null) "SMS" else "MMS"} · ${if (msg.incoming) "Received" else msg.status.ifBlank { "Outgoing" }}")
                Text("Recorded: ${DateFormat.getDateTimeInstance().format(Date(msg.date))}")
                if (msg.mediaKey != null) Text(if (msg.mediaKey.startsWith("mms:")) "Stored in Android’s MMS database." else "Private DialSpace MMS record.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { messageInfo = null }) { Text("Done") } })
    }
    actionMessage?.let { msg ->
        AlertDialog(onDismissRequest = { actionMessage = null }, title = { Text("Message actions") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MessageAction(Icons.Default.ContentCopy, "Copy entire message") { actionMessage = null; copyMessage(msg) }
                MessageAction(Icons.Default.Forward, "Forward") { actionMessage = null; prepareForward(msg) }
                if (!msg.incoming && msg.type == 5) MessageAction(Icons.Default.Refresh, "Retry failed message") { actionMessage = null; prepareForward(msg, retry = true) }
                MessageAction(Icons.Default.CheckBox, "Select multiple") { actionMessage = null; selectedKeys = setOf(msg.stableKey) }
                if (msg.incoming && protectionKey(msg.sender) != null) MessageAction(Icons.Default.Shield, "Spam & blocking") { actionMessage = null; protectSender = msg.sender }
                MessageAction(Icons.Default.Info, "Message details") { actionMessage = null; messageInfo = msg }
                MessageAction(Icons.Default.Delete, "Delete message", enabled = msg.canDelete, destructive = true) { actionMessage = null; pendingDelete = listOf(msg) }
            }
        }, confirmButton = { TextButton(onClick = { actionMessage = null }) { Text("Close") } })
    }
    protectSender?.let { sender -> SenderProtectionDialog(sender, onClose = { protectSender = null }, onChanged = { revision++ }) }
    if (groupDetails && thread > 0) ConversationDetailsDialog(
        title = conversationName(destination),
        participants = (mmsRecipients(destination) ?: emptyList()).map { number -> name(number) to number },
        messageCount = messages.size, photoMessageCount = messages.count { it.hasPhoto },
        preferences = settings(thread), onPreferences = { change -> updatePreferences(setOf(thread), change) },
        onSharedMedia = { groupDetails = false; sharedMedia = true }, onClose = { groupDetails = false })
    if (sharedMedia && thread > 0) SharedMediaDialog(conversationName(destination), messages,
        onImage = { images, index -> expandedImages = images; expandedIndex = index }, onClose = { sharedMedia = false })
    if (expandedImages.isNotEmpty()) FullScreenPhotos(expandedImages, expandedIndex, onClose = { expandedImages = emptyList() },
        onSave = { part -> startSave(part) },
        onShare = { part -> runManagement { shareMessageAttachment(context, part) } })
    if (ready && recoveryOpen) MmsRecoveryDialog(issues,
        onClose = { recoveryOpen = false },
        onSetup = { recoveryOpen = false; groupSettings = true },
        onRefresh = { revision++ })
    if (groupSettings) {
        val sub = defaultMmsSubscription()
        val identity = remember(context) { GroupIdentity(context) }
        var own by remember(sub) { mutableStateOf(identity.configured(sub)) }
        AlertDialog(onDismissRequest = { groupSettings = false }, title = { Text("Group messaging setup") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("DialSpace needs to recognize your own cellular number to route incoming group replies safely. This setting applies to your current default SMS SIM. Leave blank to try Android’s SIM number.")
                OutlinedTextField(own, { own = it }, label = { Text("Your cellular number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                Text("Use your carrier number (not a Google Voice test number).", style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(enabled = own.isBlank() || smsDestination(own) != null, onClick = {
                try { identity.set(sub, own); groupSettings = false; revision++ }
                catch (e: Exception) { error = e.message; groupSettings = false }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { groupSettings = false }) { Text("Cancel") } })
    }
    if (warning) AlertDialog(onDismissRequest = { warning = false }, title = { Text("Set DialSpace as default SMS app?") }, text = { Text("DialSpace will receive your texts and picture messages. RCS is unsupported. Carrier compatibility varies and incoming MMS may be lost if delivery fails. Test a text and a picture in both directions before relying on it. You can switch back in Android settings.") }, confirmButton = { TextButton(onClick = {
        warning = false
        val rm = context.getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_SMS)) roleRequest.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
        else error = "SMS role is not available on this device."
    }) { Text("Continue to Android") } }, dismissButton = { TextButton(onClick = { warning = false }) { Text("Cancel") } })
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (inConversation || composing) IconButton(enabled = !managementBusy && !sending && !preparing, onClick = { leaveConversation() }) { Icon(Icons.Default.ArrowBack, "Back to conversations") }
            Column(Modifier.weight(1f)) {
                Text(if (inConversation) conversationName(destination) else if (composing) "New message" else "Messages", style = if (inConversation) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (inConversation) if ((mmsRecipients(destination)?.size ?: 0) > 1) "Group MMS · ${mmsRecipients(destination)?.size} participants" else "SMS / MMS" else if (ready) "Your conversations" else "Text messaging", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (inConversation && smsDestination(destination) != null) IconButton(enabled = !managementBusy && !sending && !preparing, onClick = { onCall(destination) }) { Icon(Icons.Default.Call, "Call contact") }
            if (thread > 0 && selectedKeys.isEmpty()) IconButton(enabled = !managementBusy && !sending && !preparing, onClick = { threadSearchOpen = !threadSearchOpen; if (!threadSearchOpen) clearThreadSearch() }) { Icon(Icons.Default.Search, "Search conversation") }
            if (inInbox && selectedThreads.isEmpty()) FilledTonalIconButton(enabled = !managementBusy, onClick = { pendingDirectAddress = null; fixedRecipient = false; composing = true; address = ""; body = ""; attachments = emptyList() }) { Icon(Icons.Default.Edit, "New message") }
            if (inInbox && nativeSmsBuild(context)) Box {
                IconButton(enabled = !managementBusy, onClick = { inboxMenu = true }) { Icon(Icons.Default.MoreVert, "Messaging tools") }
                DropdownMenu(expanded = inboxMenu, onDismissRequest = { inboxMenu = false }) {
                    DropdownMenuItem(text = { Text("Protection Center") }, onClick = { inboxMenu = false; onProtection() })
                    if (messagingLabAvailable(context)) DropdownMenuItem(text = { Text("Messaging Lab · test without sending") }, onClick = { inboxMenu = false; lab = true })
                    if (ready) DropdownMenuItem(text = { Text("MMS recovery") }, onClick = { inboxMenu = false; recoveryOpen = true })
                    DropdownMenuItem(text = { Text("Group messaging setup") }, onClick = { inboxMenu = false; groupSettings = true })
                    DropdownMenuItem(text = { Text("Reception diagnostics") }, onClick = { inboxMenu = false; diagnostics = true })
                    DropdownMenuItem(text = { Text("Refresh inbox") }, onClick = { inboxMenu = false; refreshAccess() })
                    DropdownMenuItem(text = { Text("Change default SMS app") }, onClick = { inboxMenu = false; context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) })
                }
            }
            if (thread > 0 && selectedKeys.isEmpty()) Box {
                IconButton(enabled = !managementBusy && !sending && !preparing, onClick = { conversationMenu = true }) { Icon(Icons.Default.MoreVert, "Conversation actions") }
                DropdownMenu(expanded = conversationMenu, onDismissRequest = { conversationMenu = false }) {
                    if (protectionKey(destination) != null) DropdownMenuItem(text = { Text("Spam & blocking") }, onClick = { conversationMenu = false; protectSender = destination })
                    DropdownMenuItem(text = { Text("Conversation details") }, onClick = { conversationMenu = false; groupDetails = true })
                    DropdownMenuItem(text = { Text("Shared media") }, onClick = { conversationMenu = false; sharedMedia = true })
                    DropdownMenuItem(text = { Text(if (settings(thread).pinned) "Unpin" else "Pin conversation") }, onClick = { conversationMenu = false; updatePreferences(setOf(thread)) { it.copy(pinned = !it.pinned) } })
                    DropdownMenuItem(text = { Text(if (settings(thread).muted) "Unmute" else "Mute notifications") }, onClick = { conversationMenu = false; updatePreferences(setOf(thread)) { it.copy(muted = !it.muted) } })
                    DropdownMenuItem(text = { Text(if (settings(thread).hidePreview) "Use global preview setting" else "Hide notification previews") }, onClick = { conversationMenu = false; updatePreferences(setOf(thread)) { it.copy(hidePreview = !it.hidePreview) } })
                    DropdownMenuItem(text = { Text(if (settings(thread).archived) "Restore to inbox" else "Archive") }, onClick = {
                        conversationMenu = false; val id = thread; val archive = !settings(id).archived; leaveConversation(); archiveThreads(setOf(id), archive)
                    })
                    DropdownMenuItem(text = { Text("Mark unread") }, enabled = messages.any { it.incoming }, onClick = {
                        conversationMenu = false; val last = messages.lastOrNull { it.incoming }; leaveConversation(); if (last != null) runManagement { repository.markUnread(last) }
                    })
                    DropdownMenuItem(text = { Text("Delete conversation") }, enabled = messages.isNotEmpty() && messages.all { it.canDelete }, onClick = { conversationMenu = false; deleteThread = thread; pendingDelete = messages })
                }
            }
        }
        if (thread > 0 && selectedKeys.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selectedKeys = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") }
                    Text("${selectedKeys.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    IconButton(enabled = !managementBusy && messages.any { it.stableKey in selectedKeys } && messages.none { it.stableKey in selectedKeys && !it.canDelete }, onClick = { pendingDelete = messages.filter { it.stableKey in selectedKeys } }) { Icon(Icons.Default.Delete, "Delete selected messages") }
                }
            }
        }
        if (inInbox && selectedThreads.isNotEmpty()) {
            val ids = selectedThreads
            val allArchived = ids.all { settings(it).archived }
            val selectedRows = rows.filter { it.threadId in ids }
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selectedThreads = emptySet() }) { Icon(Icons.Default.Close, "Clear conversation selection") }
                    Text("${ids.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    IconButton(enabled = !managementBusy, onClick = { markThreadsRead(ids) }) { Icon(Icons.Default.DoneAll, "Mark selected conversations read") }
                    IconButton(enabled = !managementBusy, onClick = { archiveThreads(ids, !allArchived) }) { Icon(if (allArchived) Icons.Default.Unarchive else Icons.Default.Archive, if (allArchived) "Restore selected conversations" else "Archive selected conversations") }
                    IconButton(enabled = !managementBusy && selectedRows.isNotEmpty() && selectedRows.all { it.canDelete }, onClick = { requestDeleteThreads(ids) }) { Icon(Icons.Default.Delete, "Delete selected conversations") }
                }
            }
        }
        if (managementBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (info != null) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) { Text(info!!, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodySmall) }
        if (!ready) {
            if (fixedRecipient) {
                Text(if (nativeSmsBuild(context)) "Allow DialSpace to access SMS to see this conversation."
                    else "SMS is unavailable on this device. You can open this number in your default messaging app.",
                    style = MaterialTheme.typography.bodyMedium)
                if (nativeSmsBuild(context)) {
                    if (!role) OutlinedButton(onClick = { warning = true }, modifier = Modifier.fillMaxWidth()) { Text("Set default SMS app") }
                    else OutlinedButton(onClick = { if (holdsSmsRole(context)) permissionRequest.launch(smsPermissions) }, modifier = Modifier.fillMaxWidth()) { Text("Allow SMS permissions") }
                }
                TextButton(onClick = { openExternal() }) { Text("Open in default messaging app") }
                Spacer(Modifier.weight(1f))
            } else if (composing) {
                OutlinedTextField(address, { updateRecipient(it) }, Modifier.fillMaxWidth(), label = { Text("To: phone number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), label = { Text("Message") }, minLines = 2, maxLines = 5)
                Button(onClick = { openExternal() }, modifier = Modifier.fillMaxWidth()) { Text("Continue in messaging app") }
                if (!role && nativeSmsBuild(context)) OutlinedButton(onClick = { warning = true }, modifier = Modifier.fillMaxWidth()) { Text("Set default SMS app") }
                if (role) OutlinedButton(onClick = { if (holdsSmsRole(context)) permissionRequest.launch(smsPermissions) }, modifier = Modifier.fillMaxWidth()) { Text("Allow SMS permissions") }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Text and picture messages", style = MaterialTheme.typography.titleLarge)
                            Text(if (role) "Allow SMS permissions to load your conversations and send messages."
                                else "Choose DialSpace as your default SMS app to receive texts and photos here. Your phone app setting stays the same.")
                            if (!nativeSmsBuild(context)) Text("Android does not offer SMS on this device.")
                            else if (!role) Button(onClick = { warning = true }, modifier = Modifier.fillMaxWidth()) { Text("Set default SMS app") }
                            else {
                                Button(onClick = { if (holdsSmsRole(context)) permissionRequest.launch(smsPermissions) }, modifier = Modifier.fillMaxWidth()) { Text("Allow SMS permissions") }
                                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }) { Text("Open app permissions") }
                            }
                            Text("SMS and MMS use your carrier plan. RCS chats stay in your previous app.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!role) TextButton(onClick = { openExternal() }) { Text("Open current messaging app") }
                    else TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) { Text("Change default SMS app") }
                }
            }
        } else if (inInbox) {
            if (issues.isNotEmpty()) TextButton(onClick = { recoveryOpen = true }) {
                Text(if (issues.all { it.busy }) "Downloading MMS…" else "MMS recovery (${issues.size}) · Review")
            }
            if (nativeHistoryUnavailable) Text("Android’s MMS database could not be read. Private and SMS messages are still available.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            if (android.os.Build.VERSION.SDK_INT >= 33 && !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)) TextButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Enable message notifications") }
            if (!contactAccess) TextButton(onClick = { contactPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow contacts to show names") }
            OutlinedTextField(query, { query = it; selectedThreads = emptySet() }, Modifier.fillMaxWidth(), placeholder = { Text("Search messages, contacts, photos") }, leadingIcon = { Icon(Icons.Default.Search, null) }, trailingIcon = { if (query.isNotBlank()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } else IconButton(onClick = { searchMode = if (searchMode == MessageSearchFilter.ATTACHMENTS.name) MessageSearchFilter.ALL.name else MessageSearchFilter.ATTACHMENTS.name; selectedThreads = emptySet() }) { Icon(Icons.Default.PhotoLibrary, "Search attachments") } }, shape = RoundedCornerShape(24.dp), singleLine = true)
            InboxFilterBar(InboxFilter.valueOf(inboxFilter)) { inboxFilter = it.name; selectedThreads = emptySet(); info = null }
            if (inboxFilter != InboxFilter.SPAM.name && spamReasons.isNotEmpty()) {
                TextButton(onClick = { inboxFilter = InboxFilter.SPAM.name; selectedThreads = emptySet(); query = ""; searchMode = MessageSearchFilter.ALL.name }) {
                    Icon(Icons.Default.Shield, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("Spam · ${spamReasons.size} to review")
                }
            }
            if (inboxFilter == InboxFilter.SPAM.name) {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Shield, null)
                        Column(Modifier.weight(1f)) {
                            Text("${spamReasons.size} conversations to review", style = MaterialTheme.typography.titleSmall)
                            Text("Messages stay saved. Mark a sender safe to restore them.", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = onProtection) { Text("Manage") }
                    }
                }
            }
            if (query.isNotBlank() || searchMode != MessageSearchFilter.ALL.name) SearchFilterBar(MessageSearchFilter.valueOf(searchMode)) { searchMode = it.name; selectedThreads = emptySet() }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (loadError) { Text("Couldn't read the SMS inbox."); TextButton(onClick = { revision++ }) { Text("Retry") } }
            val mode = MessageSearchFilter.valueOf(searchMode)
            val activeSearch = query.isNotBlank() || mode == MessageSearchFilter.ATTACHMENTS
            val scoped = remember(threads, preferences, inboxFilter, activeSearch, spamReasons) {
                organizedConversations(threads, preferences, InboxFilter.valueOf(inboxFilter), searchArchive = activeSearch, spamThreads = spamReasons.keys)
            }
            val scopedIds = remember(scoped) { scoped.map { it.threadId }.toSet() }
            val matches = remember(rows, query, mode, scopedIds, activeSearch) {
                if (activeSearch) rows.filter { it.threadId in scopedIds && it.type != 3 && messageMatches(it, query, mode) }.sortedByDescending { it.date } else emptyList()
            }
            val matchingThreads = remember(matches) { matches.map { it.threadId }.toSet() }
            val filtered = if (!activeSearch) scoped else if (mode == MessageSearchFilter.ALL) scoped.filter {
                it.address.contains(query.trim(), true) || conversationName(it.address).contains(query.trim(), true) || it.threadId in matchingThreads
            } else emptyList()
            if (selectedThreads.isNotEmpty() && filtered.isNotEmpty()) {
                val visibleIds = filtered.map { it.threadId }.toSet()
                TextButton(onClick = { selectedThreads = if (selectedThreads.containsAll(visibleIds)) selectedThreads - visibleIds else selectedThreads + visibleIds }) {
                    Text(if (selectedThreads.containsAll(visibleIds)) "Deselect visible conversations" else "Select all visible conversations")
                }
            }
            val threadMap = remember(threads) { threads.associateBy { it.threadId } }
            if (!loading && !loadError && filtered.isEmpty() && matches.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(if (activeSearch) Icons.Default.Search else if (inboxFilter == InboxFilter.ARCHIVED.name) Icons.Default.Archive else Icons.Default.ChatBubbleOutline, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(if (activeSearch) "No matches" else when (InboxFilter.valueOf(inboxFilter)) {
                    InboxFilter.ALL -> "No conversations"
                    InboxFilter.UNREAD -> "You're all caught up"
                    InboxFilter.FAVORITES -> "No favorites yet"
                    InboxFilter.ARCHIVED -> "No archived conversations"
                    InboxFilter.SPAM -> "Spam inbox is clear"
                }, style = MaterialTheme.typography.titleLarge)
                Text(if (activeSearch) "Try a different name, number or message." else when (InboxFilter.valueOf(inboxFilter)) {
                    InboxFilter.ALL -> "Compose a message or open Archived."
                    InboxFilter.UNREAD -> "Read conversations remain in All."
                    InboxFilter.FAVORITES -> "Star a conversation from its menu."
                    InboxFilter.ARCHIVED -> "Archived conversations will appear here."
                    InboxFilter.SPAM -> "Flagged conversations will appear here."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (activeSearch && filtered.isNotEmpty()) item { Text("Conversations", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleSmall) }
                items(filtered, key = { "thread:${it.threadId}" }) { item ->
                    val flags = settings(item.threadId)
                    val selected = item.threadId in selectedThreads
                    val selectionMode = selectedThreads.isNotEmpty()
                    ConversationSwipe(enabled = !activeSearch && !selectionMode && !managementBusy && inboxFilter != InboxFilter.SPAM.name, archived = flags.archived, unread = item.unread > 0,
                        onRead = { markThreadsRead(setOf(item.threadId)) }, onArchive = { archiveThreads(setOf(item.threadId), !flags.archived) }) {
                        Surface(Modifier.fillMaxWidth().clickable(enabled = !managementBusy) {
                            if (selectionMode) selectedThreads = if (selected) selectedThreads - item.threadId else selectedThreads + item.threadId else openConversation(item)
                        }, shape = RoundedCornerShape(18.dp), color = if (selected) MaterialTheme.colorScheme.tertiaryContainer else if (item.unread > 0) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (selectionMode) Checkbox(checked = selected, onCheckedChange = { checked -> selectedThreads = if (checked) selectedThreads + item.threadId else selectedThreads - item.threadId })
                                else Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(48.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if ((mmsRecipients(item.address)?.size ?: 0) > 1) Icon(Icons.Default.Group, null)
                                        else Text(conversationName(item.address).take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    SearchHighlightedText(conversationName(item.address), query, style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (item.unread > 0) FontWeight.Bold else FontWeight.Medium), maxLines = 1)
                                    val draft = drafts.get(item.threadId)
                                    SearchHighlightedText(if (draft.isNotBlank()) "Draft: $draft" else (if (item.latest.incoming) "" else "You: ") + searchSnippet(item.latest.body, query), query, style = messageBodyStyle(MaterialTheme.typography.bodyMedium), maxLines = 2)
                                    if (flags.flags() != 0) ConversationBadges(flags)
                                    val reason = spamReasons[item.threadId]
                                    if (reason != null) Text(reason, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                    else if (item.latest.incoming) SpamWarning(item.latest, protection, compact = true)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(if (java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(Date(item.latest.date)) == java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(Date())) DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.latest.date)) else DateFormat.getDateInstance(DateFormat.SHORT).format(Date(item.latest.date)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (item.unread > 0) Badge { Text(item.unread.toString()) }
                                    if (!selectionMode) {
                                        var rowMenu by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(onClick = { rowMenu = true }, enabled = !managementBusy, modifier = Modifier.size(44.dp)) { Icon(Icons.Default.MoreVert, "Manage conversation") }
                                            DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                                                if (protectionKey(item.address) != null) DropdownMenuItem(text = { Text(if (spamReasons.containsKey(item.threadId)) "Review spam sender" else "Spam & blocking") }, onClick = { rowMenu = false; protectSender = item.address })
                                                DropdownMenuItem(text = { Text(if (flags.pinned) "Unpin" else "Pin") }, onClick = { rowMenu = false; updatePreferences(setOf(item.threadId)) { it.copy(pinned = !it.pinned) } })
                                                DropdownMenuItem(text = { Text(if (flags.favorite) "Remove favorite" else "Add to favorites") }, onClick = { rowMenu = false; updatePreferences(setOf(item.threadId)) { it.copy(favorite = !it.favorite) } })
                                                DropdownMenuItem(text = { Text(if (flags.muted) "Unmute" else "Mute notifications") }, onClick = { rowMenu = false; updatePreferences(setOf(item.threadId)) { it.copy(muted = !it.muted) } })
                                                DropdownMenuItem(text = { Text(if (flags.archived) "Restore to inbox" else "Archive") }, onClick = { rowMenu = false; archiveThreads(setOf(item.threadId), !flags.archived) })
                                                DropdownMenuItem(text = { Text("Mark read") }, enabled = item.unread > 0, onClick = { rowMenu = false; markThreadsRead(setOf(item.threadId)) })
                                                val lastIncoming = rows.filter { it.threadId == item.threadId && it.incoming }.maxByOrNull { it.date }
                                                DropdownMenuItem(text = { Text("Mark unread") }, enabled = lastIncoming != null && item.unread == 0, onClick = { rowMenu = false; lastIncoming?.let { msg -> runManagement { repository.markUnread(msg) } } })
                                                DropdownMenuItem(text = { Text("Select multiple") }, onClick = { rowMenu = false; selectedThreads = setOf(item.threadId) })
                                                val target = rows.filter { it.threadId == item.threadId }
                                                DropdownMenuItem(text = { Text("Delete conversation") }, enabled = target.isNotEmpty() && target.all { it.canDelete }, onClick = { rowMenu = false; deleteThread = item.threadId; pendingDelete = target })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (activeSearch && matches.isNotEmpty() && selectedThreads.isEmpty()) {
                    item { Text(if (mode == MessageSearchFilter.ATTACHMENTS) "${matches.size} attachment matches" else "${matches.size} message matches", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall) }
                    items(matches, key = { "match:${it.stableKey}" }) { message ->
                        val item = threadMap[message.threadId]
                        if (item != null) Surface(Modifier.fillMaxWidth().clickable(enabled = !managementBusy) { openConversation(item, message, query.trim()) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (message.hasPhoto) Icons.Default.Photo else if (message.hasAttachment) Icons.Default.AttachFile else Icons.Default.ChatBubbleOutline, null, tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SearchHighlightedText(conversationName(item.address), query, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    val searchingBody = message.body.contains(query.trim(), true) || !message.hasAttachment
                                    val text = if (searchingBody) message.body else attachmentSearchText(message)
                                    SearchHighlightedText(searchSnippet(text.ifBlank { "Attachment" }, query), query, maxLines = 3)
                                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(message.date)) + if (settings(item.threadId).archived) " · Archived" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChevronRight, null)
                            }
                        }
                    }
                }
            }
        } else {
            if (composing) {
                OutlinedTextField(address, { updateRecipient(it) }, Modifier.fillMaxWidth(), label = { Text("To: numbers separated by commas") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (directHistory != null) openExistingDirect(directHistory) else focusManager.clearFocus()
                    }), singleLine = true, enabled = !sending && !preparing && !resolvingShortcut)
                if (resolvingShortcut || !historyReady) {
                    if (loadError) {
                        Text("Couldn't check previous conversations.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { revision++ }) { Text("Retry history lookup") }
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Finding previous conversation…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) TextButton(onClick = { contactPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow contact suggestions") }
                var contactQuery by rememberSaveable { mutableStateOf("") }
                OutlinedTextField(contactQuery, { contactQuery = it }, Modifier.fillMaxWidth(), label = { Text("Find a contact (optional)") }, singleLine = true)
                if (contactQuery.isNotBlank()) {
                    contacts.filter { it.name.contains(contactQuery, true) || it.numbers.any { n -> n.number.contains(contactQuery) } }.take(5).forEach { contact ->
                        contact.numbers.filter { smsDestination(it.number) != null }.take(3).forEach { number ->
                            TextButton(enabled = !sending && !preparing && !resolvingShortcut, onClick = {
                                val previous = if (address.isBlank()) emptyList() else mmsRecipients(address)
                                if (previous == null) error = "Finish or correct the entered numbers first."
                                else { updateRecipient((previous + requireNotNull(smsDestination(number.number))).distinct().joinToString(", ")); contactQuery = "" }
                            }) { Text("${contact.name} · ${number.number}") }
                        }
                    }
                }
                if (directHistory != null) {
                    // Show history immediately without locking a partially typed recipient
                    // or preventing the user from adding more group MMS recipients.
                    OutlinedButton(
                        enabled = !managementBusy && !sending && !preparing,
                        onClick = { openExistingDirect(directHistory) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open existing conversation") }
                    val previousMessages = remember(rows, directHistory.threadId) {
                        rows.filter { it.threadId == directHistory.threadId && it.type != 3 }
                            .sortedWith(compareByDescending<SmsRow> { it.date }.thenByDescending { it.id })
                    }
                    LazyColumn(Modifier.weight(1f), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)) {
                        items(previousMessages, key = { it.stableKey }) { previous ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (previous.incoming) Arrangement.Start else Arrangement.End) {
                                Column(Modifier.fillMaxWidth(.84f), horizontalAlignment = if (previous.incoming) Alignment.Start else Alignment.End) {
                                    if (previous.incoming) SpamWarning(previous, protection)
                                    Surface(shape = RoundedCornerShape(18.dp),
                                        color = if (previous.incoming) MaterialTheme.colorScheme.surfaceVariant else bubbleColors.first,
                                        contentColor = if (previous.incoming) MaterialTheme.colorScheme.onSurfaceVariant else bubbleColors.second) {
                                        Text(previous.body.ifBlank { "Attachment" }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = messageBodyStyle())
                                    }
                                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(previous.date)), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                } else Spacer(Modifier.weight(1f))
            } else {
                if (fixedRecipient && thread <= 0 && resolvingShortcut) {
                    if (loadError) {
                        Text("Couldn't check previous conversations.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { revision++ }) { Text("Retry history lookup") }
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Finding previous conversation…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (thread > 0 && loadError) {
                    Text("Couldn't refresh this conversation. Showing available messages.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { revision++ }) { Text("Retry history lookup") }
                }
                if (nativeHistoryUnavailable) Text("Some MMS history is unavailable.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                spamReasons[thread]?.let { reason ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Spam review", style = MaterialTheme.typography.titleSmall)
                                Text(reason, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { protectSender = destination }) { Text("Review") }
                        }
                    }
                }
                val state = rememberLazyListState()
                val threadMatches = remember(messages, threadQuery) {
                    if (threadQuery.isBlank()) emptyList() else messages.filter { messageMatches(it, threadQuery, MessageSearchFilter.ALL) }
                }
                LaunchedEffect(thread, threadQuery, threadSearchOpen, threadMatches.map { it.stableKey }) {
                    if (threadSearchOpen && threadQuery.isNotBlank() && threadMatches.none { it.stableKey == highlightedKey }) threadMatches.firstOrNull()?.let { jumpTo(it) }
                }
                LaunchedEffect(thread, messages.lastOrNull()?.stableKey, jumpRequest) {
                    if (messages.isNotEmpty()) {
                        val target = jumpTarget
                        val index = messages.indexOfFirst { it.stableKey == target }
                        if (target != null && index >= 0) {
                            state.scrollToItem(index)
                            jumpTarget = null
                        } else if (target == null && highlightedKey == null) state.scrollToItem(messages.lastIndex)
                    }
                }
                if (threadSearchOpen) {
                    OutlinedTextField(threadQuery, { threadQuery = it; highlightedKey = null; jumpTarget = null }, Modifier.fillMaxWidth(),
                        label = { Text("Search this conversation") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { IconButton(onClick = { clearThreadSearch() }) { Icon(Icons.Default.Close, "Close search") } }, shape = RoundedCornerShape(20.dp))
                    val index = threadMatches.indexOfFirst { it.stableKey == highlightedKey }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (threadQuery.isBlank()) "Enter a word or phrase" else if (threadMatches.isEmpty()) "No matches" else "${(index + 1).coerceAtLeast(1)} of ${threadMatches.size}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        IconButton(enabled = threadMatches.isNotEmpty(), onClick = { jumpTo(threadMatches[(if (index < 0) threadMatches.lastIndex else (index - 1 + threadMatches.size) % threadMatches.size)]) }) { Icon(Icons.Default.KeyboardArrowUp, "Previous matching message") }
                        IconButton(enabled = threadMatches.isNotEmpty(), onClick = { jumpTo(threadMatches[(index + 1) % threadMatches.size]) }) { Icon(Icons.Default.KeyboardArrowDown, "Next matching message") }
                    }
                }
                LazyColumn(Modifier.weight(1f), state = state, verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (fixedRecipient && messages.isEmpty() && historyReady && !resolvingShortcut && !sending) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                                Text("No messages yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(messages, key = { it.stableKey }) { message ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.incoming) Arrangement.Start else Arrangement.End) {
                            if (selectedKeys.isNotEmpty()) Checkbox(checked = message.stableKey in selectedKeys, onCheckedChange = { checked -> selectedKeys = if (checked) selectedKeys + message.stableKey else selectedKeys - message.stableKey }, enabled = !managementBusy)
                            Column(Modifier.fillMaxWidth(.84f), horizontalAlignment = if (message.incoming) Alignment.Start else Alignment.End) {
                                if (message.incoming && (mmsRecipients(destination)?.size ?: 0) > 1) Text(name(message.sender), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                if (message.incoming) SpamWarning(message, protection)
                                val highlighted = message.stableKey in selectedKeys || message.stableKey == highlightedKey
                                Surface(shape = if (message.incoming) RoundedCornerShape(5.dp, 20.dp, 20.dp, 20.dp) else RoundedCornerShape(20.dp, 5.dp, 20.dp, 20.dp),
                                    color = if (highlighted) MaterialTheme.colorScheme.tertiaryContainer else if (message.incoming) MaterialTheme.colorScheme.surfaceVariant else bubbleColors.first,
                                    contentColor = if (highlighted) MaterialTheme.colorScheme.onTertiaryContainer else if (message.incoming) MaterialTheme.colorScheme.onSurfaceVariant else bubbleColors.second) {
                                    if (message.mediaKey == null) SelectableMessageText(message.body, Modifier.padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 12.dp), threadQuery, linksEnabled = selectedKeys.isEmpty() && !managementBusy)
                                    else ConversationMedia(message, query = threadQuery, linksEnabled = selectedKeys.isEmpty() && !managementBusy, onImage = { images, index -> expandedImages = images; expandedIndex = index })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(message.date)) + (if (message.mediaKey != null) " · MMS" else "") + (if (message.status.isBlank()) "" else " · ${message.status}"), style = MaterialTheme.typography.labelSmall, color = if (message.type == 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                                    IconButton(onClick = { actionMessage = message }, enabled = !managementBusy && !sending && !preparing && selectedKeys.isEmpty(), modifier = Modifier.size(48.dp)) { Icon(Icons.Default.MoreHoriz, "Message actions", modifier = Modifier.size(20.dp)) }
                                }
                            }
                        }
                    }
                }
            }
            if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (attachments.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        Text("${attachments.size} photo(s) · ${attachments.sumOf { it.bytes.size } / 1024} KB", style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            attachments.forEachIndexed { index, part ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    MediaPreview(part, maxHeight = 54.dp)
                                    IconButton(enabled = !sending && !preparing, onClick = { attachments = attachments.filterIndexed { i, _ -> i != index } }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Remove photo ${index+1}") }
                                }
                            }
                        }
                    }
                }
            }
            if ((mmsRecipients(destination)?.size ?: 0) > 1) Text("Group MMS · replies go to all participants", style = MaterialTheme.typography.labelSmall)
            if (thread > 0) {
                val state = recipientState(destination, current != null, messages, lookupExhausted, directNumberKey)
                state.message?.let { Text(it, color = if (state == RecipientState.CONFLICT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                if (state == RecipientState.CONFLICT || state == RecipientState.UNRESOLVED) {
                    TextButton(enabled = !sending && !preparing && !managementBusy, onClick = { lookupAttempt++; revision++ }) { Text("Retry recipient lookup") }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton(enabled = !managementBusy && !sending && !preparing && !resolvingShortcut && attachments.size < 4, onClick = { photoPicker.launch(arrayOf("image/*")) }) { Icon(Icons.Default.Add, "Attach photo") }
                OutlinedTextField(body, { updateBody(it) }, Modifier.weight(1f), textStyle = messageBodyStyle(), shape = RoundedCornerShape(26.dp), placeholder = { Text(if (attachments.isEmpty()) "Text message" else "Add a caption") }, maxLines = 5, enabled = !sending && !managementBusy && !resolvingShortcut)
                FilledIconButton(onClick = { send() }, enabled = !managementBusy && !sending && !preparing && !resolvingShortcut && historyReady && (body.isNotBlank() || attachments.isNotEmpty()) && mmsRecipients(destination) != null) { Icon(Icons.Default.Send, if (attachments.isEmpty() && mmsRecipients(destination)?.size == 1) "Send text" else "Send MMS") }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ConversationMedia(message: SmsRow, query: String = "", linksEnabled: Boolean = true, onImage: (List<MmsPart>, Int) -> Unit) {
    val context = LocalContext.current
    val parts by produceState<List<MmsPart>?>(null, message.mediaKey) {
        value = withContext(Dispatchers.IO) { runCatching { ConversationMms(context).parts(requireNotNull(message.mediaKey)) }.getOrDefault(emptyList()) }
    }
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val content = parts
        if (content == null) Text("Loading attachment…")
        else if (content.isEmpty()) Text("Attachment unavailable. Refresh this conversation or check MMS recovery.")
        else content.forEach { part ->
            when {
                part.mime == "text/plain" -> SelectableMessageText(part.bytes.toString(Charsets.UTF_8), query = query, linksEnabled = linksEnabled)
                part.mime.startsWith("image/") -> Box(Modifier.clickable { val images = content.filter { it.mime.startsWith("image/") }; onImage(images, images.indexOf(part)) }) { MediaPreview(part) }
                part.mime.startsWith("video/") -> Text("Video attachment · playback not implemented")
                else -> Text("${part.mime} attachment · unsupported preview")
            }
        }
    }
}

/** Tap an underlined web link to open it; long press text to select and copy.
 * Each actual SMS body or MMS text part is independently selectable. */
@Composable
private fun SelectableMessageText(body: String, modifier: Modifier = Modifier, query: String = "", linksEnabled: Boolean = true) {
    val context = LocalContext.current
    val openLink: (String) -> Unit = remember(context) { { url -> openMessageWebLink(context, url) } }
    Column(modifier) {
        SelectionContainer {
            Text(highlightedMessage(body, query, onWebLink = if (linksEnabled) openLink else null), style = messageBodyStyle())
        }
    }
}

@Composable
private fun MessageAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
        val color = if (destructive && enabled) MaterialTheme.colorScheme.error else LocalContentColor.current
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp)); Text(label, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Swipe between photos at normal scale and pinch to zoom the selected photo. */
@Composable
private fun FullScreenPhotos(photos: List<MmsPart>, initial: Int, onClose: () -> Unit, onSave: (MmsPart) -> Unit, onShare: (MmsPart) -> Unit) {
    val pager = rememberPagerState(initialPage = initial.coerceIn(0, photos.lastIndex), pageCount = { photos.size })
    var zoom by remember(pager.currentPage) { mutableStateOf(1f) }
    var pan by remember(pager.currentPage) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close viewer", tint = Color.White) }
                Text("${pager.currentPage + 1} / ${photos.size}", Modifier.weight(1f), color = Color.White)
                IconButton(onClick = { onSave(photos[pager.currentPage]) }) { Icon(Icons.Default.Save, "Save photo", tint = Color.White) }
                IconButton(onClick = { onShare(photos[pager.currentPage]); onClose() }) { Icon(Icons.Default.Share, "Share photo", tint = Color.White) }
            }
            HorizontalPager(state = pager, userScrollEnabled = zoom <= 1f, modifier = Modifier.weight(1f)) { page ->
                // At normal scale allow the pager to handle single-finger swipes. Zoom uses
                // Compose's transformable gesture detector, enabled for multi-touch.
                Box(Modifier.fillMaxSize().pointerInput(page) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1 || zoom > 1f) {
                                val change = event.calculateZoom()
                                zoom = (zoom * change).coerceIn(1f, 4f)
                                pan = if (zoom <= 1f) androidx.compose.ui.geometry.Offset.Zero else (pan + event.calculatePan()).let {
                                    androidx.compose.ui.geometry.Offset(it.x.coerceIn(-size.width.toFloat(), size.width.toFloat()), it.y.coerceIn(-size.height.toFloat(), size.height.toFloat()))
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                    Box(Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }) { MediaPreview(photos[page], maxHeight = 700.dp) }
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero }) { Text("Reset zoom", color = Color.White) }
            }
        }
    }
}

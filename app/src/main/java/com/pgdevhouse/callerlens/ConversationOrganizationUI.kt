package com.pgdevhouse.callerlens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pgdevhouse.callerlens.messaging.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun InboxFilterBar(selected: InboxFilter, onSelect: (InboxFilter) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InboxFilter.entries.forEach { filter ->
            FilterChip(selected = filter == selected, onClick = { onSelect(filter) }, label = { Text(filter.label) })
        }
    }
}
@Composable
internal fun SearchFilterBar(selected: MessageSearchFilter, onSelect: (MessageSearchFilter) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MessageSearchFilter.entries.forEach { filter ->
            FilterChip(selected = filter == selected, onClick = { onSelect(filter) }, label = { Text(filter.label) })
        }
    }
}

@Composable
internal fun highlightedMessage(value: String, query: String, onWebLink: ((String) -> Unit)? = null): androidx.compose.ui.text.AnnotatedString {
    val color = MaterialTheme.colorScheme.tertiaryContainer
    val foreground = MaterialTheme.colorScheme.onTertiaryContainer
    return remember(value, query, color, foreground, onWebLink) {
        buildAnnotatedString {
            append(value)
            searchMatchRanges(value, query).forEach { range ->
                addStyle(SpanStyle(background = color, color = foreground, fontWeight = FontWeight.SemiBold), range.first, range.last + 1)
            }
            if (onWebLink != null) messageWebLinks(value).forEach { link ->
                // Underline without overriding the bubble's contrasting text or search color.
                addLink(
                    LinkAnnotation.Url(
                        url = link.url,
                        styles = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = LinkInteractionListener { onWebLink(link.url) }
                    ),
                    start = link.start,
                    end = link.end
                )
            }
        }
    }
}

@Composable
internal fun SearchHighlightedText(value: String, query: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium, maxLines: Int = 2) {
    Text(highlightedMessage(value, query), modifier = modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationSwipe(
    enabled: Boolean, archived: Boolean, unread: Boolean,
    onRead: () -> Unit, onArchive: () -> Unit, content: @Composable () -> Unit
) {
    val canRead by rememberUpdatedState(enabled && unread)
    val canArchive by rememberUpdatedState(enabled)
    val readAction by rememberUpdatedState(onRead)
    val archiveAction by rememberUpdatedState(onArchive)
    // Return to settled after each action, including unarchive and mark-read.
    // Destructive deletion is never performed by a swipe.
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        when (value) {
            SwipeToDismissBoxValue.StartToEnd -> { if (canRead) readAction(); false }
            SwipeToDismissBoxValue.EndToStart -> { if (canArchive) archiveAction(); false }
            SwipeToDismissBoxValue.Settled -> true
        }
    })
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = enabled && unread,
        enableDismissFromEndToStart = enabled,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)),
        backgroundContent = {
            val left = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(Modifier.fillMaxSize().background(if (left) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 18.dp),
                contentAlignment = if (left) Alignment.CenterStart else Alignment.CenterEnd) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (left) Icons.Default.DoneAll else if (archived) Icons.Default.Unarchive else Icons.Default.Archive, null)
                    Text(if (left) "Mark read" else if (archived) "Restore" else "Archive", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    ) { content() }
}

@Composable
internal fun ConversationBadges(state: ConversationSettings) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.pinned) Icon(Icons.Default.PushPin, "Pinned", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
        if (state.favorite) Icon(Icons.Default.Star, "Favorite", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.tertiary)
        if (state.muted) Icon(Icons.Default.NotificationsOff, "Muted", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.hidePreview) Icon(Icons.Default.VisibilityOff, "Private notification previews", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.archived) Icon(Icons.Default.Archive, "Archived", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PreferenceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) }
    )
}

@Composable
internal fun ConversationDetailsDialog(
    title: String, participants: List<Pair<String,String>>, messageCount: Int, photoMessageCount: Int,
    preferences: ConversationSettings, onPreferences: ((ConversationSettings) -> ConversationSettings) -> Unit,
    onSharedMedia: () -> Unit, onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Close conversation details") }
                    Text("Conversation details", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(Modifier.size(72.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Box(contentAlignment = Alignment.Center) { Icon(if (participants.size > 1) Icons.Default.Group else Icons.Default.Person, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                        }
                        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("$messageCount messages · ${participants.size} recipient(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ConversationBadges(preferences)
                    }
                    Text("Participants", style = MaterialTheme.typography.titleMedium)
                    if (participants.isEmpty()) Text("Recipients not verified. Replies are disabled.", color = MaterialTheme.colorScheme.error)
                    else participants.forEach { (name, number) ->
                        val supporting: (@Composable () -> Unit)? = if (name != number) { { Text(number) } } else null
                        ListItem(headlineContent = { Text(name) }, supportingContent = supporting,
                            leadingContent = { Icon(Icons.Default.PersonOutline, null) })
                    }
                    HorizontalDivider()
                    Text("Organization", style = MaterialTheme.typography.titleMedium)
                    PreferenceRow(Icons.Default.PushPin, "Pin conversation", "Keep this conversation at the top.", preferences.pinned) { checked -> onPreferences { it.copy(pinned = checked) } }
                    PreferenceRow(Icons.Default.Star, "Favorite", "Find it in your Favorites filter.", preferences.favorite) { checked -> onPreferences { it.copy(favorite = checked) } }
                    PreferenceRow(Icons.Default.NotificationsOff, "Mute notifications", "Messages still arrive normally.", preferences.muted) { checked -> onPreferences { it.copy(muted = checked) } }
                    PreferenceRow(Icons.Default.VisibilityOff, "Hide notification previews", "Hide the sender and message in this conversation’s alerts.", preferences.hidePreview) { checked -> onPreferences { it.copy(hidePreview = checked) } }
                    PreferenceRow(Icons.Default.Archive, "Archive conversation", "Move it to Archived without deleting.", preferences.archived) { checked -> onPreferences { it.copy(archived = checked) } }
                    HorizontalDivider()
                    ListItem(modifier = Modifier.clickable(onClick = onSharedMedia),
                        headlineContent = { Text("Shared media") }, supportingContent = { Text("$photoMessageCount photo message(s)") },
                        leadingContent = { Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) })
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
internal fun SharedMediaDialog(title: String, messages: List<SmsRow>, onImage: (List<MmsPart>, Int) -> Unit, onClose: () -> Unit) {
    val photos = remember(messages) { messages.filter { it.hasPhoto }.sortedByDescending { it.date } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Close shared media") }
                    Column(Modifier.weight(1f)) {
                        Text("Shared media", style = MaterialTheme.typography.titleLarge)
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (photos.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No pictures in this conversation", style = MaterialTheme.typography.titleMedium)
                    }
                } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(photos, key = { it.stableKey }) { message -> SharedPhotoMessage(message, onImage) }
                }
            }
        }
    }
}
@Composable
private fun SharedPhotoMessage(message: SmsRow, onImage: (List<MmsPart>, Int) -> Unit) {
    val context = LocalContext.current
    val photos by produceState<List<MmsPart>?>(null, message.mediaKey) {
        value = withContext(Dispatchers.IO) {
            runCatching { ConversationMms(context).parts(requireNotNull(message.mediaKey)).filter { it.mime.startsWith("image/") } }.getOrDefault(emptyList())
        }
    }
    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(message.date)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val images = photos
    if (images == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (images.isEmpty()) Text("Unable to load this picture", style = MaterialTheme.typography.bodySmall)
    else images.chunked(3).forEachIndexed { row, parts ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEachIndexed { index, photo ->
                Surface(Modifier.weight(1f).height(100.dp).clickable { onImage(images, row * 3 + index) }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Box(contentAlignment = Alignment.Center) { MediaPreview(photo, maxHeight = 100.dp) }
                }
            }
            repeat(3 - parts.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

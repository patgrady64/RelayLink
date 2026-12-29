package com.pgdevhouse.callerlens.messaging

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.provider.BaseColumns
import android.telephony.PhoneNumberUtils
import com.pgdevhouse.callerlens.data.JournalStore
import com.pgdevhouse.callerlens.data.normalizedPhoneKey
import com.pgdevhouse.callerlens.hasPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class ProtectionEvent(val time: Long, val sender: String, val action: String, val reasons: List<String>)
internal data class SpamReview(val thread: Long, val sender: String, val reason: String, val time: Long)
internal data class ProtectionSnapshot(val options: SpamOptions, val trusted: Map<String, String>,
    val manual: Map<String, String>, val reviews: Map<Long, SpamReview>, val events: List<ProtectionEvent>) {
    fun isTrusted(sender: String) = protectionKey(sender)?.let { it in trusted } == true
    fun isManual(sender: String) = protectionKey(sender)?.let { it in manual } == true && !isTrusted(sender)
    fun review(thread: Long, address: String): String? {
        val key = protectionKey(address) ?: return null // group or unresolved recipient
        if (key in trusted) return null
        if (key in manual) return "Marked as spam by you"
        if (!options.enabled || !options.quarantine) return null
        return reviews[thread]?.takeIf { protectionKey(it.sender) == key }?.reason
    }
}

/** Do not merge alphanumeric sender IDs into numeric dial strings or group addresses. */
internal fun protectionKey(sender: String): String? {
    val raw = sender.trim()
    if (raw.isBlank() || raw.length > 80 || raw.contains(',') || raw.contains(';')) return null
    val phone = smsDestination(raw)
    if (phone != null) return "phone:" + (normalizedPhoneKey(phone) ?: phone)
    return if (raw.matches(Regex("[A-Za-z0-9][A-Za-z0-9 ._@+-]{0,79}"))) "sender:" + raw.lowercase(Locale.ROOT) else null
}

@Suppress("DEPRECATION")
internal fun ordinaryProtectionPhone(sender: String): Boolean {
    val number = smsDestination(sender) ?: return false
    return number.count(Char::isDigit) in 7..20 && runCatching { !PhoneNumberUtils.isEmergencyNumber(number) }.getOrDefault(false)
}

/** Null means contact access is unavailable. Fail open (no automatic quarantine). */
private fun knownProtectionContact(context: Context, sender: String): Boolean? {
    val number = smsDestination(sender) ?: return null
    if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) return null
    return runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(BaseColumns._ID), null, null, null)?.use { it.moveToFirst() }
    }.getOrNull()
}

internal class ProtectionStore(context: Context) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("caller_lens_protection", Context.MODE_PRIVATE)
    companion object {
        private val lock = Any()
        private val changes = MutableStateFlow(0L)
        val revision = changes.asStateFlow()
    }
    private fun changed() { changes.value++ }
    private fun strings(prefix: String): Map<String, String> = prefs.all.entries
        .filter { it.key.startsWith(prefix) && it.value is String }.associate { it.key.removePrefix(prefix) to (it.value as String) }
    fun snapshot(): ProtectionSnapshot = synchronized(lock) {
        val options = SpamOptions(prefs.getBoolean("enabled", true), prefs.getBoolean("quarantine", false),
            runCatching { SpamSensitivity.valueOf(prefs.getString("sensitivity", "BALANCED") ?: "BALANCED") }.getOrDefault(SpamSensitivity.BALANCED))
        val reviews = strings("review:").mapNotNull { (id, value) ->
            runCatching { val j = JSONObject(value); val thread = id.toLong(); thread to SpamReview(thread, j.getString("sender"), j.getString("reason"), j.getLong("time")) }.getOrNull()
        }.toMap()
        val events = runCatching {
            val a = JSONArray(prefs.getString("events", "[]") ?: "[]")
            (0 until minOf(a.length(), 100)).map { i ->
                val j = a.getJSONObject(i); val reasons = j.getJSONArray("reasons")
                ProtectionEvent(j.getLong("time"), j.getString("sender"), j.getString("action"),
                    (0 until reasons.length()).map { reasons.getString(it) })
            }
        }.getOrDefault(emptyList())
        ProtectionSnapshot(options, strings("trusted:"), strings("manual:"), reviews, events)
    }
    private fun append(editor: android.content.SharedPreferences.Editor, event: ProtectionEvent, entries: List<ProtectionEvent>) {
        val array = JSONArray()
        (listOf(event) + entries).take(100).forEach { e ->
            array.put(JSONObject().put("time", e.time).put("sender", e.sender).put("action", e.action).put("reasons", JSONArray(e.reasons)))
        }
        editor.putString("events", array.toString())
    }
    fun setOptions(options: SpamOptions) = synchronized(lock) {
        val editor = prefs.edit().putBoolean("enabled", options.enabled).putBoolean("quarantine", options.quarantine).putString("sensitivity", options.sensitivity.name)
        // Turning filtering off restores all automated reviews; re-enabling does not re-hide history.
        if (!options.enabled || !options.quarantine) strings("review:").keys.forEach { editor.remove("review:$it") }
        editor.apply(); changed()
    }
    private fun clearReviews(editor: android.content.SharedPreferences.Editor, key: String) {
        snapshot().reviews.values.filter { protectionKey(it.sender) == key }.forEach { editor.remove("review:${it.thread}") }
    }
    /** Safe/trusted is a local rule, not an Android unblock. Clears the matching caller spam label. */
    fun trust(sender: String): Boolean = synchronized(lock) {
        val key = protectionKey(sender) ?: return@synchronized false
        val previous = snapshot()
        val editor = prefs.edit().putString("trusted:$key", sender.trim()).remove("manual:$key")
        clearReviews(editor, key)
        if (smsDestination(sender) != null) JournalStore(context).setMarkedSpam(sender, false)
        append(editor, ProtectionEvent(System.currentTimeMillis(), sender.trim(), "Trusted", emptyList()), previous.events)
        editor.apply(); changed(); true
    }
    fun setSpam(sender: String, marked: Boolean): Boolean = synchronized(lock) {
        val key = protectionKey(sender) ?: return@synchronized false
        val previous = snapshot()
        val editor = prefs.edit()
        if (marked) editor.putString("manual:$key", sender.trim()).remove("trusted:$key") else editor.remove("manual:$key")
        clearReviews(editor, key)
        if (smsDestination(sender) != null) JournalStore(context).setMarkedSpam(sender, marked)
        append(editor, ProtectionEvent(System.currentTimeMillis(), sender.trim(), if (marked) "Marked spam" else "Spam label removed", emptyList()), previous.events)
        editor.apply(); changed(); true
    }
    fun removeTrust(sender: String) = synchronized(lock) {
        val key = protectionKey(sender) ?: return@synchronized
        prefs.edit().remove("trusted:$key").apply(); changed()
    }
    fun callMarkedSpam(sender: String): Boolean = synchronized(lock) {
        val key = protectionKey(sender) ?: return@synchronized false
        if (prefs.contains("trusted:$key")) return@synchronized false
        prefs.contains("manual:$key") || JournalStore(context).isMarkedSpam(sender)
    }
    fun recordSystemBlock(sender: String, blocked: Boolean) = synchronized(lock) {
        val editor = prefs.edit()
        append(editor, ProtectionEvent(System.currentTimeMillis(), sender, if (blocked) "Blocked in Android" else "Unblocked in Android", emptyList()), snapshot().events)
        editor.apply(); changed()
    }
    fun recordCallWarning(sender: String) = synchronized(lock) {
        val state = snapshot()
        val editor = prefs.edit()
        append(editor, ProtectionEvent(System.currentTimeMillis(), sender, "Call warning", listOf("Marked as spam by you")), state.events)
        editor.apply(); changed()
    }
    fun clearHistory() = synchronized(lock) { prefs.edit().remove("events").apply(); changed() }

    /** Called after provider/private persistence and before the existing notification mute gate.
     * Never deletes messages, opens links, or suppresses unresolved delivery or group messages. */
    fun received(thread: Long, sender: String, body: String, direct: Boolean): ProtectionAction {
        val key = protectionKey(sender) ?: return ProtectionAction.ALLOW
        val assessment = assessSpam(body)
        val ordinary = ordinaryProtectionPhone(sender)
        val known = if (direct && ordinary) knownProtectionContact(context, sender) else null
        return synchronized(lock) {
            val state = snapshot()
            val action = protectionAction(state.options, assessment, state.isTrusted(sender), state.isManual(sender), direct, known, ordinary)
            val old = state.reviews[thread]
            val editor = prefs.edit()
            val reasons = if (state.isManual(sender)) listOf("Marked as spam by you") else assessment.reasons
            if (action == ProtectionAction.REVIEW && !state.isManual(sender)) {
                editor.putString("review:$thread", JSONObject().put("sender", sender).put("time", System.currentTimeMillis())
                    .put("reason", reasons.joinToString(" · ")).toString())
                // Bounded state; oldest auto-review records return to the normal inbox.
                state.reviews.values.filter { it.thread != thread }.sortedByDescending { it.time }.drop(199).forEach { editor.remove("review:${it.thread}") }
            } else if (direct && old != null && protectionKey(old.sender) == key) editor.remove("review:$thread")
            if (action != ProtectionAction.ALLOW) append(editor, ProtectionEvent(System.currentTimeMillis(), sender,
                if (action == ProtectionAction.REVIEW) "Sent to Spam" else "Warning", reasons), state.events)
            if (action != ProtectionAction.ALLOW || old != null) {
                // If persistence fails, never suppress an ordinary notification on this basis.
                val saved = editor.commit(); changed()
                if (!saved && action == ProtectionAction.REVIEW) ProtectionAction.WARN else action
            } else action
        }
    }
}

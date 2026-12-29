package com.pgdevhouse.callerlens.data

import android.content.Context
import org.json.JSONObject

// App-private preferences; excluded from Android backup by resource rules.
data class JournalEntry(val id: String, val number: String, val name: String, val callDate: Long,
    val note: String = "", val tags: String = "", val reminder: Long = 0, val completed: Boolean = false)
data class CallerProfile(val label: String = "", val note: String = "", val identityName: String = "")
class JournalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("caller_lens_journal", Context.MODE_PRIVATE)
    private fun decode(value: Any?): JournalEntry? = runCatching {
        val j = JSONObject(value as String); JournalEntry(j.getString("id"), j.optString("number"),
            j.optString("name"), j.getLong("date"), j.optString("note"), j.optString("tags"), j.optLong("reminder"), j.optBoolean("completed"))
    }.getOrNull()
    fun entries(): List<JournalEntry> = prefs.all.filterKeys { it.startsWith("entry:") }.values.mapNotNull(::decode).sortedByDescending { it.callDate }
    fun entryFor(call: CallHistoryEntry): JournalEntry? = decode(prefs.getString("entry:call:${call.id}:${call.date}", null))
    fun reminderSignature(): String = prefs.getString("reminder_signature", "").orEmpty()
    fun setReminderSignature(signature: String) { prefs.edit().putString("reminder_signature", signature).apply() }
    fun fromCall(call: CallHistoryEntry) = entryFor(call) ?: JournalEntry("call:${call.id}:${call.date}",
        call.number, call.name.orEmpty(), call.date)
    fun save(entry: JournalEntry): Boolean = prefs.edit().putString("entry:${entry.id}", JSONObject()
        .put("id",entry.id).put("number",entry.number).put("name",entry.name).put("date",entry.callDate)
        .put("note",entry.note).put("tags",entry.tags).put("reminder",entry.reminder).put("completed",entry.completed).toString()).commit()
    fun remove(id: String): Boolean = prefs.edit().remove("entry:$id").commit()
    fun profile(number: String): CallerProfile {
        val key = normalizedPhoneKey(number) ?: return CallerProfile()
        return runCatching { val j = JSONObject(prefs.getString("profile:$key", "{}").orEmpty()); CallerProfile(j.optString("label"), j.optString("note"), j.optString("identityName")) }.getOrDefault(CallerProfile())
    }
    fun saveProfile(number: String, profile: CallerProfile): Boolean {
        val key = normalizedPhoneKey(number) ?: return false
        val editor = prefs.edit()
        if (profile.label.isBlank() && profile.note.isBlank() && profile.identityName.isBlank()) editor.remove("profile:$key")
        else editor.putString("profile:$key", JSONObject().put("label",profile.label).put("note",profile.note).put("identityName",profile.identityName).toString())
        return editor.commit()
    }
    // Separate keys keep spam labels independent of names, notes and tags.
    private fun spamKey(number: String): String? =
        if (canMarkCallerSpam(number, true)) normalizedPhoneKey(number)?.let { "spam:$it" } else null
    fun isMarkedSpam(number: String): Boolean = spamKey(number)?.let { prefs.getBoolean(it, false) } ?: false
    fun setMarkedSpam(number: String, marked: Boolean): Boolean {
        val key = spamKey(number) ?: return false
        val editor = prefs.edit()
        if (marked) editor.putBoolean(key, true) else editor.remove(key)
        return editor.commit()
    }
    fun latestNote(number: String): String? {
        val key = normalizedPhoneKey(number) ?: return null
        return entries().firstOrNull { normalizedPhoneKey(it.number) == key && it.note.isNotBlank() }?.note
    }
}

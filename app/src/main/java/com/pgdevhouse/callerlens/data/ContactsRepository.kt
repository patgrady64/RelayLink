package com.pgdevhouse.callerlens.data

import android.content.Context
import android.content.ContentUris
import android.net.Uri
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.CommonDataKinds.Phone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

data class ContactNumber(val number: String, val label: String)

data class PhoneContact(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val favorite: Boolean,
    val numbers: List<ContactNumber>,
    val photoUri: String?
) {
    val uri: Uri get() = Contacts.getLookupUri(id, lookupKey) ?: ContentUris.withAppendedId(Contacts.CONTENT_URI, id)
}

class ContactsRepository(private val context: Context) {
    suspend fun contacts(): List<PhoneContact> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val numbers = mutableMapOf<Long, MutableList<ContactNumber>>()
        val numberKeys = mutableMapOf<Long, MutableSet<String>>()
        val phoneColumns = arrayOf(Phone.CONTACT_ID, Phone.NUMBER, Phone.TYPE, Phone.LABEL)
        resolver.query(Phone.CONTENT_URI, phoneColumns, null, null, "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC")?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val number = cursor.getString(1)?.trim().orEmpty()
                if (number.isEmpty()) continue
                // Keep distinct extensions and service codes rather than stripping them.
                val key = number.filterNot { it.isWhitespace() || it in "()-" }
                if (!numberKeys.getOrPut(id) { mutableSetOf() }.add(key)) continue
                val label = Phone.getTypeLabel(context.resources, cursor.getInt(2), cursor.getString(3)).toString()
                numbers.getOrPut(id) { mutableListOf() }.add(ContactNumber(number, label))
            }
        } ?: error("Contacts phone provider unavailable")
        val columns = arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED, Contacts.PHOTO_THUMBNAIL_URI)
        val results = mutableListOf<PhoneContact>()
        resolver.query(Contacts.CONTENT_URI, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val key = cursor.getString(1) ?: continue
                val phones = numbers[id].orEmpty()
                results.add(PhoneContact(id, key, cursor.getString(2)?.takeIf { it.isNotBlank() }
                    ?: phones.firstOrNull()?.number ?: "Unnamed contact", cursor.getInt(3) != 0,
                    phones, cursor.getString(4)))
            }
        } ?: error("Contacts provider unavailable")
        val collator = Collator.getInstance(Locale.getDefault())
        results.sortedWith { a, b -> collator.compare(a.name, b.name).takeIf { it != 0 } ?: a.id.compareTo(b.id) }
    }
}

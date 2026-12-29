package com.pgdevhouse.callerlens.data

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.RawContacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class EditablePhone(val id: Long? = null, val number: String = "", val type: Int = Phone.TYPE_MOBILE, val label: String? = null)
internal data class EditableContact(val rawId: Long?, val account: String, val nameId: Long?, val name: String, val phones: List<EditablePhone>, val emails: List<EditableContactField> = emptyList(), val addresses: List<EditableContactField> = emptyList(), val notes: List<EditableContactField> = emptyList())

internal class ContactEditorRepository(private val context: Context) {
    private val resolver get() = context.contentResolver
    suspend fun load(contact: PhoneContact): List<EditableContact> = withContext(Dispatchers.IO) {
        val raws = mutableListOf<Pair<Long,String>>()
        resolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID,RawContacts.ACCOUNT_NAME), "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0", arrayOf(contact.id.toString()), null)?.use { c ->
            while(c.moveToNext()) raws.add(c.getLong(0) to (c.getString(1) ?: "Device"))
        } ?: error("Contacts unavailable")
        raws.map { (raw,account) ->
            var nameId: Long? = null
            var name = ""
            val phones = mutableListOf<EditablePhone>()
            val emails = mutableListOf<EditableContactField>()
            val addresses = mutableListOf<EditableContactField>()
            val notes = mutableListOf<EditableContactField>()
            resolver.query(Data.CONTENT_URI, arrayOf(Data._ID,Data.MIMETYPE,Data.DATA1,Data.DATA2,Data.DATA3,Data.DATA4,Data.DATA5,Data.DATA6,Data.DATA7,Data.DATA8,Data.DATA9,Data.DATA10), "${Data.RAW_CONTACT_ID} = ?", arrayOf(raw.toString()), null)?.use { c ->
                while(c.moveToNext()) when(c.getString(1)) {
                    StructuredName.CONTENT_ITEM_TYPE -> if (nameId == null) { nameId = c.getLong(0); name = c.getString(2).orEmpty() }
                    Phone.CONTENT_ITEM_TYPE -> phones.add(EditablePhone(c.getLong(0),c.getString(2).orEmpty(),c.getInt(3),c.getString(4)))
                    Email.CONTENT_ITEM_TYPE -> emails.add(EditableContactField(c.getLong(0),c.getString(2).orEmpty(),c.getInt(3),c.getString(4)))
                    Note.CONTENT_ITEM_TYPE -> notes.add(EditableContactField(c.getLong(0),c.getString(2).orEmpty()))
                    StructuredPostal.CONTENT_ITEM_TYPE -> addresses.add(EditableContactField(c.getLong(0),postalDisplay(c.getString(2),(5..11).map { c.getString(it) }),c.getInt(3),c.getString(4)))
                }
            } ?: error("Contact data unavailable")
            EditableContact(raw,account,nameId,name,phones,emails,addresses,notes)
        }
    }
    suspend fun setFavorite(contact: PhoneContact, starred: Boolean) = withContext(Dispatchers.IO) {
        check(resolver.update(contact.uri, ContentValues().apply { put(Contacts.STARRED, if (starred) 1 else 0) },null,null) > 0)
    }
    suspend fun save(original: EditableContact, name: String, phones: List<EditablePhone>, emails: List<EditableContactField>, addresses: List<EditableContactField>, notes: List<EditableContactField>) = withContext(Dispatchers.IO) {
        require(hasContactContent(name,phones.map { it.number },emails,addresses,notes))
        val ops = arrayListOf<ContentProviderOperation>()
        val rawId = original.rawId
        if (rawId == null) ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_TYPE,null).withValue(RawContacts.ACCOUNT_NAME,null).build())
        fun insert(mime: String): ContentProviderOperation.Builder = ContentProviderOperation.newInsert(Data.CONTENT_URI).apply {
            if (rawId == null) withValueBackReference(Data.RAW_CONTACT_ID,0) else withValue(Data.RAW_CONTACT_ID,rawId)
            withValue(Data.MIMETYPE,mime)
        }
        fun update(id: Long): ContentProviderOperation.Builder = ContentProviderOperation.newUpdate(Data.CONTENT_URI)
            .withSelection("${Data._ID} = ? AND ${Data.RAW_CONTACT_ID} = ?",arrayOf(id.toString(),rawId.toString())).withExpectedCount(1)
        if (name != original.name || (rawId == null && name.isNotBlank())) {
            val b = original.nameId?.let { update(it) } ?: insert(StructuredName.CONTENT_ITEM_TYPE)
            // Replace the structured name only when explicitly edited; leave all other fields untouched.
            b.withValue(StructuredName.DISPLAY_NAME,name.trim())
            if (original.nameId != null) {
                listOf(StructuredName.GIVEN_NAME,StructuredName.FAMILY_NAME,StructuredName.MIDDLE_NAME,StructuredName.PREFIX,StructuredName.SUFFIX).forEach { b.withValue(it,null) }
            }
            ops.add(b.build())
        }
        val valid = phones.filter { it.number.isNotBlank() }
        val keptIds = valid.mapNotNull { it.id }.toSet()
        original.phones.filter { it.id != null && it.id !in keptIds }.forEach { old ->
            ops.add(ContentProviderOperation.newDelete(Data.CONTENT_URI).withSelection("${Data._ID} = ? AND ${Data.RAW_CONTACT_ID} = ?",arrayOf(old.id.toString(),rawId.toString())).withExpectedCount(1).build())
        }
        valid.forEach { phone ->
            if (phone.id == null) ops.add(insert(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER,phone.number.trim()).withValue(Phone.TYPE,phone.type).withValue(Phone.LABEL,phone.label).build())
            else if (original.phones.firstOrNull { it.id == phone.id } != phone) ops.add(update(phone.id).withValue(Phone.NUMBER,phone.number.trim()).withValue(Phone.TYPE,phone.type).withValue(Phone.LABEL,phone.label).build())
        }
        fun saveFields(mime: String, changes: ContactFieldChanges, postal: Boolean = false, labeled: Boolean = true) {
            changes.deleted.forEach { id ->
                ops.add(ContentProviderOperation.newDelete(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ? AND ${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",arrayOf(id.toString(),rawId.toString(),mime))
                    .withExpectedCount(1).build())
            }
            changes.inserted.forEach { field ->
                val builder = insert(mime).withValue(Data.DATA1,field.value)
                if (labeled) builder.withValue(Data.DATA2,field.type).withValue(Data.DATA3,field.label)
                ops.add(builder.build())
            }
            changes.updated.forEach { (old,field) ->
                val builder = update(requireNotNull(field.id))
                if (old.value != field.value) {
                    builder.withValue(Data.DATA1,field.value)
                    // A changed free-form postal address replaces its old components;
                    // Android's provider can parse the new formatted address. Label-only
                    // edits and unrelated contact changes leave every component intact.
                    if (postal) listOf(StructuredPostal.STREET,StructuredPostal.POBOX,StructuredPostal.NEIGHBORHOOD,
                        StructuredPostal.CITY,StructuredPostal.REGION,StructuredPostal.POSTCODE,StructuredPostal.COUNTRY).forEach { builder.withValue(it,null) }
                }
                if (labeled && old.type != field.type) builder.withValue(Data.DATA2,field.type)
                if (labeled && old.label != field.label) builder.withValue(Data.DATA3,field.label)
                ops.add(builder.build())
            }
        }
        saveFields(Email.CONTENT_ITEM_TYPE,contactFieldChanges(original.emails,emails))
        saveFields(StructuredPostal.CONTENT_ITEM_TYPE,contactFieldChanges(original.addresses,addresses),postal = true)
        saveFields(Note.CONTENT_ITEM_TYPE,contactFieldChanges(original.notes,notes),labeled = false)
        if (ops.isNotEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY,ops)
    }
}

package com.pgdevhouse.callerlens.data

/** A single optional contact detail, retaining the provider row ID and label. */
internal data class EditableContactField(val id: Long? = null, val value: String = "", val type: Int = 1, val label: String? = null)

internal data class ContactFieldChanges(
    val deleted: List<Long>,
    val inserted: List<EditableContactField>,
    val updated: List<Pair<EditableContactField, EditableContactField>>
)

internal fun contactFieldChanges(original: List<EditableContactField>, edited: List<EditableContactField>): ContactFieldChanges {
    val valid = edited.filter { it.value.isNotBlank() }
    val previous = original.mapNotNull { field -> field.id?.let { it to field } }.toMap()
    val kept = valid.mapNotNull { it.id }.toSet()
    require(kept.all { it in previous } && kept.size == valid.count { it.id != null })
    return ContactFieldChanges(
        deleted = previous.keys.filter { it !in kept },
        inserted = valid.filter { it.id == null }.map { it.copy(value = it.value.trim()) },
        updated = valid.mapNotNull { field ->
            val old = previous[field.id] ?: return@mapNotNull null
            val next = field.copy(value = if (field.value == old.value) old.value else field.value.trim())
            if (old == next) null else old to next
        }
    )
}

internal fun hasContactContent(name: String, numbers: List<String>, emails: List<EditableContactField>, addresses: List<EditableContactField>, notes: List<EditableContactField>): Boolean =
    name.isNotBlank() || numbers.any { it.isNotBlank() } || emails.any { it.value.isNotBlank() } || addresses.any { it.value.isNotBlank() } || notes.any { it.value.isNotBlank() }

/** Prefer the provider's formatted address; preserve access to component-only addresses. */
internal fun postalDisplay(formatted: String?, components: List<String?>): String =
    formatted?.takeIf { it.isNotBlank() } ?: components.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString("\n")

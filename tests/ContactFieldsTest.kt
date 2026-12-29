package com.pgdevhouse.callerlens.data

fun main() {
    var passed = 0
    fun verify(ok: Boolean, label: String) { check(ok) { label }; passed++ }
    val email = EditableContactField(1, "person@example.com", 2)
    val address = EditableContactField(2, "10 Main St\nBaltimore, MD", 1)
    val note = EditableContactField(3, "Met at work\nLikes hiking")
    fun changes(old: List<EditableContactField>, new: List<EditableContactField>) = contactFieldChanges(old,new)
    verify(!hasContactContent("", listOf(" "), emptyList(), emptyList(), emptyList()), "blank contact")
    verify(hasContactContent("Name", emptyList(), emptyList(), emptyList(), emptyList()), "name only")
    verify(hasContactContent("", emptyList(), listOf(email), emptyList(), emptyList()), "email only")
    verify(hasContactContent("", emptyList(), emptyList(), listOf(address), emptyList()), "address only")
    verify(hasContactContent("", emptyList(), emptyList(), emptyList(), listOf(note)), "notes only")
    val noChange = changes(listOf(email,address,note),listOf(email,address,note))
    verify(noChange.deleted.isEmpty() && noChange.inserted.isEmpty() && noChange.updated.isEmpty(), "unchanged fields")
    val changed = changes(listOf(email,address,note),listOf(email,address,note.copy(value="New note\nSecond line")))
    verify(changed.updated.single() == (note to note.copy(value="New note\nSecond line")) && changed.deleted.isEmpty(), "notes update only")
    verify(changes(listOf(note),listOf(note.copy(value="  "))).deleted == listOf(3L), "clear note")
    verify(changes(listOf(email),emptyList()).deleted == listOf(1L), "remove email")
    verify(changes(listOf(address),listOf(address.copy(type=2))).updated.single().second.value == address.value, "label-only update")
    verify(changes(emptyList(),listOf(EditableContactField(value="  line 1\nline 2  "))).inserted.single().value == "line 1\nline 2", "multiline insertion")
    verify(changes(emptyList(),listOf(EditableContactField(),EditableContactField(value="a@b.example"),EditableContactField(value="c@d.example"))).inserted.size==2, "multiple addresses, ignore empty")
    verify(postalDisplay("Formatted",listOf("Street","City"))=="Formatted", "formatted postal address")
    verify(postalDisplay(null,listOf("Street",null,"City"," "))=="Street\nCity", "component-only postal address")
    verify(runCatching { changes(listOf(note),listOf(note,note)) }.isFailure, "duplicate provider id")
    verify(runCatching { changes(listOf(note),listOf(email)) }.isFailure, "unknown provider id")
    println("$passed contact field checks passed")
}

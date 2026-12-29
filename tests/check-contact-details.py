from pathlib import Path
base = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/pgdevhouse/callerlens'
editor = (base/'ContactEditor.kt').read_text()
repo = (base/'data/ContactEditorRepository.kt').read_text()
view = (base/'ContactsScreen.kt').read_text()
checks = {
    'All three editable fields': all(f'current.{name}.ifEmpty' in editor for name in ('emails','addresses','notes')),
    'All fields passed to save': 'repo.save(current,name,phones,emails,addresses,notes)' in editor,
    'Email keyboard': 'KeyboardType.Email' in editor,
    'Multiline notes': '"Personal notes", "Note", notes, { notes = it }, saving, multiline = true' in editor,
    'Native notes loaded': 'Note.CONTENT_ITEM_TYPE -> notes.add' in repo,
    'Native notes saved without label metadata': 'saveFields(Note.CONTENT_ITEM_TYPE,contactFieldChanges(original.notes,notes),labeled = false)' in repo,
    'Native emails and addresses saved': all(f'saveFields({mime}.CONTENT_ITEM_TYPE,contactFieldChanges(original.{field},{field})' in repo for mime,field in [('Email','emails'),('StructuredPostal','addresses')]),
    'Atomic provider changes': 'resolver.applyBatch(ContactsContract.AUTHORITY,ops)' in repo,
    'Scoped deletion': '${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?' in repo,
    'Existing details shown': all(f'flatMap {{ it.{name} }}' in view for name in ('emails','addresses','notes')),
    'Details reload after save': 'detailsRevision++; onChanged()' in view,
    'Email action explicit': 'Intent.ACTION_SENDTO, Uri.fromParts("mailto", email.value, null)' in view,
}
for label, passed in checks.items():
    assert passed, label
    print('PASS:', label)
print(f'{len(checks)} source checks passed')

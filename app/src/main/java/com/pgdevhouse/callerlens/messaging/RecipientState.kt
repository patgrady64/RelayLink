package com.pgdevhouse.callerlens.messaging

/** What to tell the user about replying. Only VERIFIED has a usable recipient set;
 * sending still validates the destination and thread on its own. */
internal enum class RecipientState(val message: String?) {
    VERIFIED(null),
    LOADING("Loading conversation…"),
    VERIFYING("Verifying recipients…"),
    NO_REPLY("This sender doesn't use a phone number, so replies aren't available."),
    CONFLICT("Replies are off because this thread lists different recipients. Start a new message to choose who receives it."),
    UNRESOLVED("Recipients couldn't be verified. Retry, or start a new message to choose who receives it.")
}

internal fun recipientState(destination: String, loaded: Boolean, rows: List<SmsRow>, exhausted: Boolean,
                            canonicalKey: (String) -> String = { it }): RecipientState {
    if (mmsRecipients(destination) != null) return RecipientState.VERIFIED
    val addresses = rows.map { it.address }.filter { it.isNotBlank() }
    val sets = addresses.mapNotNull { mmsRecipients(it)?.map(canonicalKey)?.toSet() }.distinct()
    return when {
        addresses.isNotEmpty() && sets.isEmpty() -> RecipientState.NO_REPLY
        !exhausted -> if (loaded) RecipientState.VERIFYING else RecipientState.LOADING
        sets.size > 1 -> RecipientState.CONFLICT
        else -> RecipientState.UNRESOLVED
    }
}

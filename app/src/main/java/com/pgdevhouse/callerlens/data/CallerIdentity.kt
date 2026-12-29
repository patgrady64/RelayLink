package com.pgdevhouse.callerlens.data

enum class IdentitySource(val label: String) {
    CONTACT("Saved contact"), PERSONAL("Name you saved"), NETWORK("Network caller ID"), DIRECTORY("OpenStreetMap listing · unverified")
}
data class CallerIdentity(val name: String, val source: IdentitySource)

// Never treat a phone number or generic placeholder as an identified person.
fun meaningfulCallerName(value: String?, number: String): String? {
    val name = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (name.lowercase() in setOf("unknown", "unknown caller", "private", "private caller", "unavailable", "anonymous", "restricted", "no caller id")) return null
    if (name.all { it.isDigit() || it in "+-(). " }) return null
    if (name == number.trim()) return null
    return name
}

fun resolveCallerIdentity(number: String, allowed: Boolean, contact: String?, personal: String?, network: String?, directory: String? = null): CallerIdentity? {
    if (!allowed) return null
    return listOf(contact to IdentitySource.CONTACT, personal to IdentitySource.PERSONAL, network to IdentitySource.NETWORK, directory to IdentitySource.DIRECTORY)
        .firstNotNullOfOrNull { (name, source) -> meaningfulCallerName(name, number)?.let { CallerIdentity(it, source) } }
}

fun canMarkCallerSpam(number: String, allowed: Boolean): Boolean = allowed && isDirectoryNumber(number)

// Public directory queries must not contain MMI codes, extensions, withheld or short numbers.
fun isDirectoryNumber(number: String): Boolean {
    val raw = number.trim()
    return raw.isNotEmpty() && raw.all { it in "0123456789+()- ." } &&
        raw.count { it in '0'..'9' } in 7..15 && raw.count { it == '+' } <= 1 && ('+' !in raw || raw.startsWith('+'))
}

// All recent calls expose lookup for presented directory numbers, regardless of identity.
fun canLookUpRecentCaller(number: String, allowed: Boolean): Boolean =
    allowed && isDirectoryNumber(number)

// Only the selected number is sent to the search engine. Do not attach call metadata.
data class CallerSearchQueries(val broad: String, val exactFormats: String, val spamReports: String)

fun callerSearchQueries(number: String, countryIso: String = ""): CallerSearchQueries? {
    val raw = number.trim().takeIf(::isDirectoryNumber) ?: return null
    val digits = raw.filter { it in '0'..'9' }
    val nanpRegion = countryIso.equals("US", true) || countryIso.equals("CA", true)
    val national = when {
        digits.length == 11 && digits.startsWith('1') && (raw.startsWith('+') || nanpRegion) -> digits.drop(1)
        digits.length == 10 && !raw.startsWith('+') && nanpRegion -> digits
        else -> null
    }
    val broad = national ?: (if (raw.startsWith('+')) "+$digits" else digits)
    val formats = linkedSetOf(broad, raw, digits)
    if (national != null) {
        val area = national.substring(0, 3)
        val prefix = national.substring(3, 6)
        val line = national.substring(6)
        formats.add("$area-$prefix-$line")
        formats.add("($area) $prefix-$line")
        formats.add("+1$national")
        formats.add("+1 $area-$prefix-$line")
    }
    return CallerSearchQueries(
        broad = broad,
        exactFormats = formats.joinToString(" OR ") { "\"$it\"" },
        spamReports = "$broad spam"
    )
}

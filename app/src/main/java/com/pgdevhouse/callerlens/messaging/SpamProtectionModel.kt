package com.pgdevhouse.callerlens.messaging

/** Explainable, local-only rules. Scores are not probabilities or reputation data. */
internal enum class SpamSensitivity(val label: String, val threshold: Int) {
    LOW("Conservative", 6), BALANCED("Balanced", 4), HIGH("Sensitive", 3)
}
internal data class SpamOptions(val enabled: Boolean = true, val quarantine: Boolean = false, val sensitivity: SpamSensitivity = SpamSensitivity.BALANCED)
internal data class SpamAssessment(val score: Int, val reasons: List<String>, val protectDelivery: Boolean) {
    fun suspicious(sensitivity: SpamSensitivity) = score >= sensitivity.threshold
    val level get() = if (score >= 6) "High risk" else "Possible spam"
}
internal enum class ProtectionAction { ALLOW, WARN, REVIEW }

private val url = Regex("""(?i)(?:https?://|www\.)[^\s<>]+""")
private val urgency = Regex("""\b(urgent|act now|immediately|final notice|within 24 hours|last chance|expires today|suspended|locked|overdue)\b""")
private val money = Regex("""\b(gift cards?|wire transfer|crypto(?:currency)?|bitcoin|pay(?:ment)? (?:now|required|fee)|unpaid (?:toll|fee)|claim (?:your|a) (?:prize|refund)|processing fee)\b""")
private val credential = Regex("""\b(verify (?:your |the )?(?:account|identity|payment)|confirm (?:your |the )?(?:account|password|card)|(?:send|share|reply with|provide) (?:your |the )?(?:password|pin|verification code|security code|one.time code|otp)|reset your password)\b""")
private val lure = Regex("""\b(you (?:won|have won)|free (?:gift|money|prize)|guaranteed (?:returns|income)|unclaimed (?:prize|refund)|lottery winner)\b""")
private val impersonation = Regex("""\b(package (?:delivery|held|undeliverable)|delivery (?:failed|exception)|unpaid toll|tax refund|bank account|account (?:suspended|locked)|customs fee)\b""")
private val shortener = Regex("""(?i)^(?:https?://|www\.)(?:bit\.ly|tinyurl\.com|t\.co|is\.gd|cutt\.ly|rb\.gy)(?:[/:?#]|$)""")
private val protectedText = Regex("""\b(verification|security|authentication|login|sign.in|one.time|2fa|otp|passcode|access code|confirmation code|appointment|prescription|medical|hospital|emergency|safety alert|weather alert|evacuat\w*)\b""")
private val code = Regex("""\b(?:code is|code:|your code|do not share|never share)""")

internal fun assessSpam(body: String): SpamAssessment {
    // Regexes operate on a bounded prefix; text is never sent to a network service.
    val text = body.take(16000).lowercase(java.util.Locale.ROOT)
    val links = url.findAll(text).take(20).map { it.value }.toList()
    val reasons = mutableListOf<String>()
    var score = 0
    fun add(points: Int, reason: String) { score += points; reasons += reason }
    if (links.isNotEmpty()) add(1, "Contains a web link")
    if (links.any { shortener.containsMatchIn(it) || it.contains('@') || it.contains("xn--") || it.startsWith("http://") }) add(2, "Link is shortened, unencrypted, or obscures its destination")
    if (urgency.containsMatchIn(text)) add(1, "Pressures you to act quickly")
    if (money.containsMatchIn(text)) add(2, "Requests payment or unusual money transfer")
    if (credential.containsMatchIn(text)) add(3, "Requests account or credential action")
    if (lure.containsMatchIn(text)) add(2, "Promises a prize or unusually easy money")
    if (impersonation.containsMatchIn(text)) add(1, "Uses a common impersonation theme")
    return SpamAssessment(score, reasons, body.length > 16000 || protectedText.containsMatchIn(text) || code.containsMatchIn(text))
}

internal fun protectionAction(options: SpamOptions, assessment: SpamAssessment, trusted: Boolean,
    manual: Boolean, direct: Boolean, contactKnown: Boolean?, ordinaryPhone: Boolean): ProtectionAction {
    // Manual user classification is distinct from automatic heuristics. Group chats are never quarantined.
    if (manual && !trusted) return if (direct) ProtectionAction.REVIEW else ProtectionAction.WARN
    if (trusted || !options.enabled || !assessment.suspicious(options.sensitivity)) return ProtectionAction.ALLOW
    return if (options.quarantine && direct && ordinaryPhone && contactKnown == false && !assessment.protectDelivery)
        ProtectionAction.REVIEW else ProtectionAction.WARN
}

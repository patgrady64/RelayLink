package com.pgdevhouse.callerlens.data

import java.text.Normalizer
import java.util.Locale

/** Pure T9 logic; matches word prefixes and full names without punctuation. */
object DialSearch {
    val letters = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ")
    fun encode(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .uppercase(Locale.ROOT).mapNotNull { ch -> letters.entries.firstOrNull { ch in it.value }?.key ?: ch.takeIf { it in '0'..'9' } }.joinToString("")
    fun matches(name: String, number: String, query: String): Boolean {
        if (query.isEmpty() || query.any { it !in '0'..'9' && it != '+' }) return false
        val digits = query.filter { it in '0'..'9' }
        if (digits.isEmpty()) return false
        if (number.filter { it in '0'..'9' }.contains(digits)) return true
        if (query.startsWith('+')) return false
        return encode(name).startsWith(digits) || name.split(Regex("[\\s,.-]+")).any { encode(it).startsWith(digits) }
    }
}

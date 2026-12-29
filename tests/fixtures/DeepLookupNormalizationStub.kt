package com.pgdevhouse.callerlens.data
// Test double for libphonenumber: CSV tests cover parsing and aggregation, not real numbering metadata.
enum class DataSource { OSM, FTC, FCC }
fun deepNumberKey(number: String, region: String = "US"): String? {
    val digits = number.filter(Char::isDigit).removePrefix("1").let { if(number.filter(Char::isDigit).length == 10) number.filter(Char::isDigit) else it }
    return if (digits.length == 10) "+1$digits" else null
}

package com.pgdevhouse.callerlens.data

import java.io.InputStream
import java.io.PushbackReader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// RFC 4180-style CSV, including quoted commas, escaped quotes, and multiline fields.
private class ComplaintCsv(input: InputStream) : AutoCloseable {
    private val reader = PushbackReader(input.bufferedReader(Charsets.UTF_8), 1)
    private var chars = 0L
    fun next(): List<String>? {
        val fields = mutableListOf<String>(); val field = StringBuilder(); var quoted = false; var seen = false
        while (true) {
            val ch = reader.read()
            if (ch == -1) {
                require(!quoted) { "Unclosed CSV quote" }
                return if (!seen) null else fields + field.toString()
            }
            seen = true; chars++
            require(chars <= 150L*1024*1024 && field.length <= 8192 && fields.size < 100) { "CSV exceeds import limits" }
            when {
                ch == 34 && quoted -> {
                    val peek = reader.read()
                    if (peek == 34) { field.append('"'); chars++ } else { quoted = false; if (peek != -1) reader.unread(peek) }
                }
                ch == 34 && field.isEmpty() -> quoted = true
                ch == 44 && !quoted -> { fields.add(field.toString()); field.setLength(0) }
                ch == 10 && !quoted -> return fields + field.toString()
                ch == 13 && !quoted -> { val peek = reader.read(); if (peek != 10 && peek != -1) reader.unread(peek); return fields + field.toString() }
                else -> field.append(ch.toChar())
            }
        }
    }
    override fun close() = reader.close()
}
private fun header(s: String) = s.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }
private fun cleanField(s: String) = s.replace(Regex("\\s+"), " ").trim().take(200)
private fun reportDate(s: String): String {
    val v = s.trim().substringBefore('T').substringBefore(' ')
    return runCatching { LocalDate.parse(v).toString() }.getOrNull()
        ?: runCatching { LocalDate.parse(v,DateTimeFormatter.ofPattern("M/d/uuuu")).toString() }.getOrDefault("")
}
private data class Aggregate(var count: Long = 0, var latest: String = "", var robo: Long = 0, val cats: MutableMap<String,Int> = mutableMapOf())

/** Convert user-selected official CSV files into a replacement snapshot. No network requests. */
fun complaintPack(inputs: List<() -> InputStream>, maxMiB: Int, expectedSource: DataSource? = null, maxRows: Long = 1_000_000, checkpoint: () -> Unit = {}): ByteArray {
    require(inputs.isNotEmpty() && inputs.size <= 40) { "Select 1–40 CSV files from one agency" }
    var source: DataSource? = null; val counts = sortedMapOf<String,Aggregate>(); var rows = 0L
    var first = ""; var latest = ""
    for (open in inputs) ComplaintCsv(open()).use { csv ->
        val headers = csv.next()?.map(::header) ?: error("Empty CSV")
        fun index(vararg aliases: String): Int = aliases.firstNotNullOfOrNull { alias -> headers.indexOf(header(alias)).takeIf { it >= 0 } } ?: -1
        val ftcCol = index("company phone number", "company phone", "originating phone number")
        val fccCol = index("caller id number")
        val type = if (ftcCol >= 0) DataSource.FTC else if (fccCol >= 0) DataSource.FCC else error("CSV must contain Company Phone Number (FTC) or Caller ID Number (FCC)")
        require(expectedSource == null || expectedSource == type) { "Unexpected complaint source" }; require(source == null || source == type) { "Import FTC and FCC files separately" }; source = type
        val dateCol = index("created date","date created","date received","complaint date","date","received date","issue date","date of issue")
        val catCol = index("subject","issue","phone issue","type of call","type of call or messge")
        val roboCol = index("recorded message or robocall","robocall")
        while (true) {
            val record = csv.next() ?: break; rows++
            if (rows % 256 == 0L) checkpoint()
            require(rows <= maxRows) { "Too many records; choose a smaller batch" }
            val number = deepNumberKey(record.getOrNull(if(type==DataSource.FTC) ftcCol else fccCol).orEmpty(), "US") ?: continue
            val a = counts.getOrPut(number) { Aggregate() }; a.count++
            val d = reportDate(record.getOrNull(dateCol).orEmpty())
            if (d.isNotBlank()) { if (first.isBlank() || d < first) first = d; latest = maxOf(latest,d); a.latest = maxOf(a.latest,d) }
            if (type == DataSource.FTC && record.getOrNull(roboCol).orEmpty().trim().lowercase() in setOf("y","yes","true","1")) a.robo++
            val category = cleanField(record.getOrNull(catCol).orEmpty())
            if (category.isNotBlank()) a.cats[category] = (a.cats[category] ?: 0) + 1
            require(counts.size <= 400_000) { "Too many distinct numbers; select a smaller batch" }
        }
    }
    require(counts.isNotEmpty()) { "No valid reported numbers found" }
    val coverage = if (first.isBlank()) "Selected CSV files; dates unavailable" else "Selected CSV files; complaint dates $first to $latest"
    val out = java.io.ByteArrayOutputStream()
    fun line(s: String) { out.write((s+"\n").toByteArray(Charsets.UTF_8)); require(out.size() <= maxMiB*1024*1024) { "Pack exceeds configured import limit" } }
    line("CALLERLENS-PACK-1\t${source!!.name}\t$coverage")
    for ((n,a) in counts) line(listOf(n,"",a.cats.maxByOrNull { it.value }?.key.orEmpty(),a.count,a.latest,a.robo).joinToString("\t"))
    return out.toByteArray()
}

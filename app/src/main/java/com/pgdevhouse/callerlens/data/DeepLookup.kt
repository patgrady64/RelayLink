package com.pgdevhouse.callerlens.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper
import java.io.InputStream
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun java.io.BufferedReader.boundedLine(): String? {
    val line = StringBuilder()
    while (true) {
        val ch = read()
        if (ch == -1) return if (line.isEmpty()) null else line.toString().trimEnd('\r')
        if (ch == 10) return line.toString().trimEnd('\r')
        require(line.length < 2048) { "Pack line too long" }
        line.append(ch.toChar())
    }
}

private val phoneUtil by lazy { PhoneNumberUtil.getInstance() }
private fun parsedNumber(number: String, region: String = Locale.getDefault().country) =
    if (!isDirectoryNumber(number)) null else runCatching { phoneUtil.parse(number, region.ifBlank { "ZZ" }) }.getOrNull()

fun deepNumberKey(number: String, region: String = Locale.getDefault().country): String? =
    parsedNumber(number, region)?.takeIf { phoneUtil.isValidNumber(it) }?.let { phoneUtil.format(it, PhoneNumberUtil.PhoneNumberFormat.E164) }

data class NumberDetails(val country: String, val region: String, val type: String, val carrier: String, val valid: Boolean)
fun numberDetails(number: String): NumberDetails? {
    val parsed = parsedNumber(number) ?: return null
    val locale = Locale.getDefault()
    val region = phoneUtil.getRegionCodeForNumber(parsed).orEmpty()
    return NumberDetails(
        if (region.isBlank() || region == "001") "+${parsed.countryCode}" else Locale("", region).getDisplayCountry(locale),
        runCatching { PhoneNumberOfflineGeocoder.getInstance().getDescriptionForNumber(parsed, locale) }.getOrDefault(""),
        phoneUtil.getNumberType(parsed).name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
        runCatching { PhoneNumberToCarrierMapper.getInstance().getNameForNumber(parsed, locale) }.getOrDefault(""),
        phoneUtil.isValidNumber(parsed)
    )
}

enum class DataSource(val label: String) { OSM("OpenStreetMap"), FTC("FTC"), FCC("FCC") }
data class PackInfo(val source: DataSource, val coverage: String, val imported: Long, val rows: Long)
data class DirectoryHit(val name: String, val category: String)
data class ComplaintHit(val count: Long, val latest: String, val category: String, val robocalls: Long)
data class DeepResult(val details: NumberDetails?, val businesses: List<DirectoryHit>, val ftc: ComplaintHit?, val fcc: ComplaintHit?, val packs: List<PackInfo>) {
    val businessName: String? get() = businesses.map { it.name }.distinct().singleOrNull()
}

class DeepLookupStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "deep_lookup.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entries(source TEXT NOT NULL, number TEXT NOT NULL, name TEXT NOT NULL, category TEXT NOT NULL, count INTEGER NOT NULL, latest TEXT NOT NULL, robo INTEGER NOT NULL, PRIMARY KEY(source,number,name,category)) WITHOUT ROWID")
        db.execSQL("CREATE INDEX entries_number ON entries(number)")
        db.execSQL("CREATE UNIQUE INDEX one_complaint_per_source ON entries(source,number) WHERE source != 'OSM'")
        db.execSQL("CREATE TABLE packs(source TEXT PRIMARY KEY, coverage TEXT NOT NULL, imported INTEGER NOT NULL, rows INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    fun packs(): List<PackInfo> = readableDatabase.rawQuery("SELECT source,coverage,imported,rows FROM packs ORDER BY source", null).use { c ->
        buildList { while (c.moveToNext()) add(PackInfo(DataSource.valueOf(c.getString(0)), c.getString(1), c.getLong(2), c.getLong(3))) }
    }
    fun clear(source: DataSource) {
        val db = writableDatabase
        db.beginTransaction()
        try { db.delete("entries", "source=?", arrayOf(source.name)); db.delete("packs", "source=?", arrayOf(source.name)); db.setTransactionSuccessful() } finally { db.endTransaction() }
        changed()
    }
    // Each pack is a complete replacement snapshot, not an additive complaint count.
    fun importPack(input: InputStream, maxMiB: Int, checkpoint: () -> Unit = {}): PackInfo {
        require(maxMiB in listOf(10,25,50,100))
        val db = writableDatabase
        db.beginTransaction()
        val result = try {
            val reader = input.bufferedReader(Charsets.UTF_8)
            val header = reader.boundedLine()?.split('\t') ?: error("Empty data pack")
            require(header.size == 3 && header[0] == "CALLERLENS-PACK-1") { "Not a RelayLink data pack" }
            val source = DataSource.valueOf(header[1]); val coverage = header[2]
            require(coverage.isNotBlank() && coverage.length <= 250)
            db.delete("entries", "source=?", arrayOf(source.name))
            var bytes = header.joinToString("\t").toByteArray().size.toLong() + 1
            var rows = 0L
            db.compileStatement("INSERT INTO entries VALUES (?,?,?,?,?,?,?)").use { stmt ->
                while (true) {
                    if (rows % 256L == 0L) checkpoint()
                    val line = reader.boundedLine() ?: break
                    bytes += line.toByteArray(Charsets.UTF_8).size + 1L
                    require(bytes <= maxMiB * 1024L * 1024L && line.length <= 2048 && rows < 1_000_000) { "Pack exceeds import limit" }
                    if (line.isBlank()) continue
                    val p = line.split('\t')
                    require(p.size == 6 && Regex("\\+[1-9][0-9]{6,14}").matches(p[0])) { "Invalid pack record at ${rows+1}" }
                    val count = p[3].toLong(); val robo = p[5].toLong()
                    require(count in 0..100_000_000 && robo in 0..count && p[1].length <= 200 && p[2].length <= 200 && (p[4].isEmpty() || Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(p[4])))
                    require(if (source == DataSource.OSM) p[1].isNotBlank() && count == 0L else p[1].isEmpty() && count > 0)
                    stmt.clearBindings(); stmt.bindString(1,source.name); stmt.bindString(2,p[0]); stmt.bindString(3,p[1]); stmt.bindString(4,p[2]); stmt.bindLong(5,count); stmt.bindString(6,p[4]); stmt.bindLong(7,robo); stmt.executeInsert(); rows++
                }
            }
            require(rows > 0) { "Pack has no records; previous data kept" }
            val now = System.currentTimeMillis()
            db.execSQL("INSERT OR REPLACE INTO packs VALUES (?,?,?,?)", arrayOf<Any>(source.name, coverage, now, rows))
            checkpoint()
            db.setTransactionSuccessful()
            PackInfo(source,coverage,now,rows)
        } finally { db.endTransaction() }
        changed()
        return result
    }
    fun lookup(number: String, includeDetails: Boolean = true): DeepResult {
        val key = deepNumberKey(number)
        val matches = mutableListOf<DirectoryHit>(); var ftc: ComplaintHit? = null; var fcc: ComplaintHit? = null
        if (key != null) readableDatabase.rawQuery("SELECT source,name,category,count,latest,robo FROM entries WHERE number=?", arrayOf(key)).use { c ->
            while (c.moveToNext()) when (c.getString(0)) {
                "OSM" -> matches.add(DirectoryHit(c.getString(1),c.getString(2)))
                "FTC" -> ftc = ComplaintHit(c.getLong(3),c.getString(4),c.getString(2),c.getLong(5))
                "FCC" -> fcc = ComplaintHit(c.getLong(3),c.getString(4),c.getString(2),c.getLong(5))
            }
        }
        return DeepResult(if (includeDetails) numberDetails(number) else null,matches,ftc,fcc,packs())
    }
    companion object {
        private val updates = MutableStateFlow(0L)
        val revision = updates.asStateFlow()
        private fun changed() { updates.update { it + 1L } }
        suspend fun find(context: Context, number: String, includeDetails: Boolean = true): DeepResult? = withContext(Dispatchers.IO) {
            runCatching { DeepLookupStore(context).use { it.lookup(number, includeDetails) } }.getOrNull()
        }
    }
}

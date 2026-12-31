package com.pgdevhouse.callerlens.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DAY_MS = 24L * 60L * 60L * 1000L

data class NumberStats(
    val total: Int = 0,
    val missed: Int = 0,
    val rejected: Int = 0,
    val answered: Int = 0,
    val blocked: Int = 0,
    val lastCallMillis: Long? = null,
    val days: Int = 7,
    val lastCallType: Int? = null
)

data class RecentCaller(
    val number: String,
    val cachedName: String?,
    val count: Int,
    val lastCallMillis: Long,
    val lastType: Int
)

data class CallHistoryEntry(
    val id: Long, val number: String, val name: String?, val type: Int, val date: Long, val presentation: Int, val duration: Long = 0
)

class CallLogRepository(private val context: Context) {

    suspend fun statsFor(number: String, days: Int = 7): NumberStats = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext NumberStats(days = days)
        val targetKey = normalizedPhoneKey(number) ?: return@withContext NumberStats(days = days)

        val cutoff = System.currentTimeMillis() - days * DAY_MS
        var total = 0
        var missed = 0
        var rejected = 0
        var answered = 0
        var blocked = 0
        var lastCall: Long? = null
        var lastType: Int? = null

        val projection = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE)

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            val numberIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val typeIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val dateIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)

            while (cursor.moveToNext()) {
                val rowNumber = cursor.getString(numberIndex) ?: continue
                if (normalizedPhoneKey(rowNumber) != targetKey) continue

                // Older calls only supply the "last call" date; they aren't counted.
                val date = cursor.getLong(dateIndex)
                if (date < cutoff) {
                    val type = cursor.getInt(typeIndex)
                    if (lastCall == null && type in listOf(CallLog.Calls.INCOMING_TYPE, CallLog.Calls.MISSED_TYPE,
                            CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE)) {
                        lastCall = date
                        lastType = type
                    }
                    continue
                }

                when (cursor.getInt(typeIndex)) {
                    CallLog.Calls.INCOMING_TYPE -> {
                        total++
                        answered++
                    }
                    CallLog.Calls.MISSED_TYPE -> {
                        total++
                        missed++
                    }
                    CallLog.Calls.REJECTED_TYPE -> {
                        total++
                        rejected++
                    }
                    CallLog.Calls.BLOCKED_TYPE -> {
                        total++
                        blocked++
                    }
                    else -> continue
                }

                if (lastCall == null || date > lastCall!!) {
                    lastCall = date
                    lastType = cursor.getInt(typeIndex)
                }
            }
        }

        NumberStats(total, missed, rejected, answered, blocked, lastCall, days, lastType)
    }

    suspend fun recentCallers(days: Int = 30, limit: Int = 100): List<RecentCaller> = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext emptyList()

        val cutoff = System.currentTimeMillis() - days * DAY_MS
        val grouped = linkedMapOf<String, MutableRecentCaller>()
        val projection = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE
        )

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            "${CallLog.Calls.DATE} >= ?",
            arrayOf(cutoff.toString()),
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            val numberIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val nameIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
            val typeIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val dateIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)

            while (cursor.moveToNext()) {
                val type = cursor.getInt(typeIndex)
                if (type !in setOf(
                        CallLog.Calls.INCOMING_TYPE,
                        CallLog.Calls.MISSED_TYPE,
                        CallLog.Calls.REJECTED_TYPE,
                        CallLog.Calls.BLOCKED_TYPE
                    )
                ) continue

                val number = cursor.getString(numberIndex) ?: continue
                val key = normalizedPhoneKey(number) ?: continue
                val date = cursor.getLong(dateIndex)
                val existing = grouped[key]
                if (existing == null) {
                    grouped[key] = MutableRecentCaller(
                        number = number,
                        cachedName = cursor.getString(nameIndex),
                        count = 1,
                        lastCallMillis = date,
                        lastType = type
                    )
                } else {
                    existing.count++
                }
            }
        }

        grouped.values
            .sortedByDescending { it.lastCallMillis }
            .take(limit)
            .map { RecentCaller(it.number, it.cachedName, it.count, it.lastCallMillis, it.lastType) }
    }

    // Individual call-log entries, separate from the incoming-only frequency analysis.
    suspend fun callHistory(days: Int = 30, limit: Int = 300): List<CallHistoryEntry> = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext emptyList()
        val columns = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.DURATION)
        try {
            val entries = mutableListOf<CallHistoryEntry>()
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, columns, "${CallLog.Calls.DATE} >= ?",
                arrayOf((System.currentTimeMillis() - days * DAY_MS).toString()), "${CallLog.Calls.DATE} DESC")?.use { cursor ->
                while (entries.size < limit && cursor.moveToNext()) {
                    entries.add(CallHistoryEntry(cursor.getLong(0), cursor.getString(1).orEmpty(), cursor.getString(2),
                        cursor.getInt(3), cursor.getLong(4), cursor.getInt(5), cursor.getLong(6)))
                }
            }
            entries
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    suspend fun historyFor(numbers: List<String>, limit: Int = 200): List<CallHistoryEntry> = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext emptyList()
        val keys = numbers.mapNotNull(::normalizedPhoneKey).toSet()
        if (keys.isEmpty()) return@withContext emptyList()
        val columns = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.DURATION)
        val results = mutableListOf<CallHistoryEntry>()
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, columns, "${CallLog.Calls.DATE} >= ?",
            arrayOf((System.currentTimeMillis() - 365 * DAY_MS).toString()), "${CallLog.Calls.DATE} DESC")?.use { cursor ->
            while (results.size < limit && cursor.moveToNext()) {
                val number = cursor.getString(1).orEmpty()
                if (!isUsablePhoneNumber(number, cursor.getInt(5)) || normalizedPhoneKey(number) !in keys) continue
                results.add(CallHistoryEntry(cursor.getLong(0), number, cursor.getString(2), cursor.getInt(3), cursor.getLong(4), cursor.getInt(5), cursor.getLong(6)))
            }
        } ?: error("Call log unavailable")
        results
    }

    // Null means unavailable, rather than a misleading empty/zero history.
    suspend fun insightHistory(number: String? = null, days: Int? = null): List<InsightCall>? = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext null
        val key = number?.let(::normalizedPhoneKey)
        if (number != null && key == null) return@withContext null
        val columns = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE,
            CallLog.Calls.DATE, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.DURATION)
        val cutoff = days?.let { System.currentTimeMillis() - it * DAY_MS }
        val result = mutableListOf<InsightCall>()
        try {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, columns,
                cutoff?.let { "${CallLog.Calls.DATE} >= ?" }, cutoff?.let { arrayOf(it.toString()) },
                "${CallLog.Calls.DATE} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val raw = cursor.getString(0).orEmpty()
                    val rowKey = if (isUsablePhoneNumber(raw, cursor.getInt(4))) normalizedPhoneKey(raw) else null
                    if (key != null && rowKey != key) continue
                    val direction = when (cursor.getInt(2)) {
                        CallLog.Calls.INCOMING_TYPE -> Direction.ANSWERED
                        CallLog.Calls.OUTGOING_TYPE -> Direction.OUTGOING
                        CallLog.Calls.MISSED_TYPE -> Direction.MISSED
                        CallLog.Calls.REJECTED_TYPE -> Direction.REJECTED
                        CallLog.Calls.BLOCKED_TYPE -> Direction.BLOCKED
                        else -> Direction.OTHER
                    }
                    result.add(InsightCall(cursor.getLong(3), cursor.getLong(5), direction, rowKey,
                        cursor.getString(1).takeIf { rowKey != null }, raw.takeIf { rowKey != null }.orEmpty()))
                }
                result
            }
        } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
    }

    private fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    private data class MutableRecentCaller(
        val number: String,
        val cachedName: String?,
        var count: Int,
        val lastCallMillis: Long,
        val lastType: Int
    )
}

package com.pgdevhouse.callerlens.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Direction { ANSWERED, OUTGOING, MISSED, REJECTED, BLOCKED, OTHER }
data class InsightCall(val date: Long, val duration: Long, val direction: Direction, val key: String? = null, val name: String? = null, val number: String = "")
data class DailyActivity(val date: LocalDate, val incoming: Int, val outgoing: Int)
data class CallerContext(val last: Long?, val first: Long?, val week: Int, val month: Int, val today: Int,
    val hour: Int, val answered: Int, val missed: Int, val rejected: Int, val blocked: Int, val short: Int,
    val outgoing: Int, val daily: List<DailyActivity>)
data class FrequentCaller(val key: String, val name: String, val number: String, val count: Int)
data class CallAnalytics(val total: Int, val incoming: Int, val outgoing: Int, val answered: Int, val missed: Int,
    val rejected: Int, val blocked: Int, val other: Int, val seconds: Long, val averageSeconds: Long,
    val longestSeconds: Long, val daily: List<DailyActivity>, val top: List<FrequentCaller>, val busyHour: Int?)

private fun Direction.isIncoming() = this in setOf(Direction.ANSWERED, Direction.MISSED, Direction.REJECTED, Direction.BLOCKED)
private fun InsightCall.day(zone: ZoneId) = Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
private fun InsightCall.connected() = direction == Direction.ANSWERED || (direction == Direction.OUTGOING && duration > 0)
private fun daySeries(calls: List<InsightCall>, days: Int, now: Long, zone: ZoneId): List<DailyActivity> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val groups = calls.groupBy { it.day(zone) }
    return (days - 1 downTo 0).map { offset ->
        val date = today.minusDays(offset.toLong())
        val rows = groups[date].orEmpty()
        DailyActivity(date, rows.count { it.direction.isIncoming() }, rows.count { it.direction == Direction.OUTGOING })
    }
}
fun callerContext(calls: List<InsightCall>, now: Long, zone: ZoneId = ZoneId.systemDefault()): CallerContext {
    val valid = calls.filter { it.date <= now && it.direction != Direction.OTHER }
    val incoming = valid.filter { it.direction.isIncoming() }
    val week = incoming.filter { it.date >= now - 7L * 86400000 }
    val month = incoming.filter { it.date >= now - 30L * 86400000 }
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return CallerContext(valid.maxOfOrNull { it.date }, valid.minOfOrNull { it.date }, week.size, month.size,
        incoming.count { it.day(zone) == today }, incoming.count { it.date >= now - 3600000 },
        week.count { it.direction == Direction.ANSWERED }, week.count { it.direction == Direction.MISSED },
        week.count { it.direction == Direction.REJECTED }, week.count { it.direction == Direction.BLOCKED },
        week.count { it.direction == Direction.ANSWERED && it.duration in 1..10 },
        valid.count { it.direction == Direction.OUTGOING }, daySeries(incoming, 7, now, zone))
}
fun analytics(calls: List<InsightCall>, days: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): CallAnalytics {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val start = today.minusDays((days - 1).toLong())
    val rows = calls.filter { it.date <= now && !it.day(zone).isBefore(start) }
    val connected = rows.filter { it.connected() }
    val seconds = connected.sumOf { it.duration.coerceAtLeast(0) }
    val top = rows.filter { it.key != null && it.direction != Direction.OTHER }.groupBy { it.key!! }
        .map { (key, group) -> val latest = group.maxBy { it.date }; FrequentCaller(key, group.firstNotNullOfOrNull { it.name?.takeIf(String::isNotBlank) } ?: latest.number, latest.number, group.size) }
        .sortedWith(compareByDescending<FrequentCaller> { it.count }.thenBy { it.name }).take(8)
    val hours = rows.filter { it.direction != Direction.OTHER }.groupingBy { Instant.ofEpochMilli(it.date).atZone(zone).hour }.eachCount()
    val busy = hours.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key
    fun count(d: Direction) = rows.count { it.direction == d }
    return CallAnalytics(rows.size, rows.count { it.direction.isIncoming() }, count(Direction.OUTGOING), count(Direction.ANSWERED),
        count(Direction.MISSED), count(Direction.REJECTED), count(Direction.BLOCKED), count(Direction.OTHER), seconds,
        if (connected.isEmpty()) 0 else seconds / connected.size, connected.maxOfOrNull { it.duration } ?: 0,
        daySeries(rows, days, now, zone), top, busy)
}

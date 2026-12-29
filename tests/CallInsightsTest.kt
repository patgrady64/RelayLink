import com.pgdevhouse.callerlens.data.*
import java.time.Instant
import java.time.ZoneId
fun main() {
    val now = Instant.parse("2026-12-15T15:00:00Z").toEpochMilli()
    val day = 86400000L
    val zone = ZoneId.of("America/New_York")
    val calls = listOf(
        InsightCall(now - 1000, 0, Direction.MISSED, "a", "Alice", "4105550100"),
        InsightCall(now - 1800000, 8, Direction.ANSWERED, "a", "Alice", "4105550100"),
        InsightCall(now - 3*day, 0, Direction.REJECTED, "a", null, "4105550100"),
        InsightCall(now - 5*day, 0, Direction.BLOCKED, "a", null, "4105550100"),
        InsightCall(now - 8*day, 60, Direction.ANSWERED, "a", null, "4105550100"),
        InsightCall(now - 10*day, 120, Direction.OUTGOING, "a", null, "4105550100"),
        InsightCall(now - 35*day, 0, Direction.MISSED, "a", null, "4105550100"),
        InsightCall(now - 100*day, 20, Direction.OUTGOING, "a", null, "4105550100"),
        InsightCall(now - 10000, 0, Direction.OTHER, null),
        InsightCall(now - 20000, 0, Direction.MISSED, null),
        InsightCall(now + 20000, 0, Direction.MISSED, "a")
    )
    val c = callerContext(calls.filter { it.key == "a" }, now, zone)
    val a = analytics(calls, 30, now, zone)
    val empty = analytics(emptyList(), 7, now, zone)
    val edge = analytics(listOf(InsightCall(Instant.parse("2026-12-15T04:30:00Z").toEpochMilli(), 0, Direction.MISSED)),1,now,zone)
    val tests = listOf(
        "7-day incoming only" to (c.week == 4), "30-day incoming only" to (c.month == 5),
        "today and recent hour" to (c.today == 2 && c.hour == 2), "first retained call" to (c.first == now - 100*day),
        "last retained call" to (c.last == now - 1000), "7-day outcomes" to (c.answered == 1 && c.missed == 1 && c.rejected == 1 && c.blocked == 1),
        "short answered calls" to (c.short == 1), "relationship outgoing" to (c.outgoing == 2),
        "daily buckets" to (c.daily.size == 7 && c.daily.last().incoming == 2 && c.daily.sumOf { it.incoming } == 4),
        "30-day totals" to (a.total == 8 && a.incoming == 6 && a.outgoing == 1 && a.other == 1),
        "talk duration" to (a.seconds == 188L && a.averageSeconds == 62L && a.longestSeconds == 120L),
        "all categories reconcile" to (a.total == a.answered + a.outgoing + a.missed + a.rejected + a.blocked + a.other),
        "unknown numbers not grouped" to (a.top.size == 1 && a.top.single().count == 6),
        "daily directions" to (a.daily.size == 30 && a.daily.sumOf { it.incoming } == 6 && a.daily.sumOf { it.outgoing } == 1),
        "empty history" to (empty.total == 0 && empty.averageSeconds == 0L && empty.busyHour == null && empty.daily.size == 7),
        "local calendar boundary" to (edge.total == 0),
        "empty caller context" to (callerContext(emptyList(),now,zone).first == null)
    )
    tests.forEach { (label, pass) -> check(pass) { "FAIL: $label" }; println("PASS: $label") }
    println("${tests.size} tests passed")
}

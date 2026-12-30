import com.pgdevhouse.callerlens.data.CallOutcome

fun main() {
    check((1..7).map { CallOutcome.of(it) }.distinct().size == 7)
    check(CallOutcome.of(3) == CallOutcome.MISSED && CallOutcome.of(5) == CallOutcome.DECLINED)
    check(CallOutcome.of(99) == CallOutcome.UNKNOWN)
    println("Call outcome tests passed")
}

import com.pgdevhouse.callerlens.messaging.*

fun main() {
    fun row(a: String) = SmsRow(1, 1, a, "x", 1, 1, false)
    fun state(d: String, loaded: Boolean, rows: List<SmsRow>, done: Boolean) = recipientState(d, loaded, rows, done)
    check(state("+15550100", true, listOf(row("+15550100")), false) == RecipientState.VERIFIED)
    check(state("", false, emptyList(), false) == RecipientState.LOADING)
    check(state("", true, emptyList(), false) == RecipientState.VERIFYING)
    check(state("", true, listOf(row("MYBANK")), false) == RecipientState.NO_REPLY)
    check(state("", true, listOf(row("+15550100"), row("+15550101")), true) == RecipientState.CONFLICT)
    check(state("", true, listOf(row("")), true) == RecipientState.UNRESOLVED)
    println("Recipient state tests passed")
}

import com.pgdevhouse.callerlens.messaging.dndActive

fun main() {
    check((2..4).all { dndActive(it) })
    check(!dndActive(0) && !dndActive(1))
    println("DND policy tests passed")
}

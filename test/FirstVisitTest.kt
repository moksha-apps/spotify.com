package applet

fun main() {
    check(FirstVisit.pending(null, hasSlot = false))
    check(!FirstVisit.pending(null, hasSlot = true))
    for (hasSlot in listOf(true, false)) {
        check(FirstVisit.pending(true, hasSlot))
        check(!FirstVisit.pending(false, hasSlot))
    }
    check(FirstVisit.step(true, ready = false, busy = true) == FirstVisit.Opening)
    check(FirstVisit.step(true, ready = true, busy = false) == FirstVisit.Choose)
    check(FirstVisit.step(true, ready = false, busy = false) == FirstVisit.Continue)
    check(FirstVisit.step(false, ready = false, busy = true) == FirstVisit.Continue)
    check(FirstVisit.step(false, ready = true, busy = false) == FirstVisit.Continue)
    println("First visit checks passed")
}

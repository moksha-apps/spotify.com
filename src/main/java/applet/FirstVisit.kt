package applet

// An existing browser slot predates the welcome screen on an upgrade.
// On a fresh install the slot can be created before the first choice.
internal enum class FirstVisit {
    Opening, Choose, Continue;

    companion object {
        fun pending(saved: Boolean?, hasSlot: Boolean) = saved ?: !hasSlot

        fun step(pending: Boolean, ready: Boolean, busy: Boolean): FirstVisit = when {
            !pending -> Continue
            ready -> Choose
            busy -> Opening
            else -> Continue // Leave startup recovery and browser selection accessible.
        }
    }
}

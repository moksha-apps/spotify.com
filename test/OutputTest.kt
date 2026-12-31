package applet

fun main() {
    for (code in listOf("connect", "cast", "remote", "pending", "failed", "timeout", "unknown")) {
        val status = Output.from(code)
        check(!status.allowsClock && status.code == code)
        check(status.title.isNotBlank() && status.detail.isNotBlank())
    }
    check(Output.from("") == Output.Unspecified)
    check(Output.from("here").allowsClock)
    check(!Output.from("future value").allowsClock)
    check(Output.Pending.title != Output.Failed.title && Output.Timeout.title != Output.Pending.title)
    for (picker in listOf(false, true)) for (volume in listOf(false, true)) {
        val hint = DeviceControls(Output.Cast, picker, volume).hint
        check(("volume" in hint) == volume)
        check(("device menu" in hint) == picker)
    }
    println("Output checks passed")
}

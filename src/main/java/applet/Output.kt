package applet

// Only fixed codes leave the page. A device name never reaches Compose.
internal enum class Output(val code: String, val title: String, val detail: String) {
    Unspecified("", "Spotify player", "Check the player and output device in Spotify."),
    Here("here", "This device", "Spotify lists this device. Check sound in the player."),
    Connect("connect", "Spotify Connect", "Spotify shows another output. Use Spotify to check the active device."),
    Cast("cast", "Casting", "Spotify shows a Cast destination. Use Spotify to manage playback there."),
    Remote("remote", "Remote connection", "The browser reports a remote connection. Check the active device in Spotify."),
    Pending("pending", "Connecting…", "A device connection is in progress. Wait for Spotify to confirm the output."),
    Failed("failed", "Transfer failed", "Spotify reported a connection failure. Check the active device before trying again."),
    Timeout("timeout", "Transfer timed out", "Spotify timed out. Check which device is active before trying again."),
    Unknown("unknown", "Check output", "The output is unclear. Check the active device in Spotify.");

    val allowsClock get() = this == Unspecified || this == Here

    companion object {
        fun from(code: String) = entries.firstOrNull { it.code == code } ?: Unknown
    }
}

internal data class DeviceControls(val output: Output = Output.Unspecified, val picker: Boolean = false, val volume: Boolean = false,
    /** Spotify shows only its small bar, so what plays can't be read here. */
    val folded: Boolean = false) {
    val hint get() = when {
        picker && volume -> "Use Spotify’s device menu to switch output and its volume slider to adjust sound."
        picker -> "Use Spotify’s device menu to choose the output."
        volume -> "Use the volume slider in Spotify to adjust sound."
        else -> ""
    }
}

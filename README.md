# Spotify for Android

This Kotlin and Jetpack Compose applet opens Spotify's web player in separate Moksha browser profiles. It is an early development build. The [website map](docs/site.md) records desktop observations. The [product spec](SPEC.md) describes intended journeys. See [verification](docs/verification.md) for observed device behavior. A website control does not establish native support.

## Build the default Dev APK

The manifest is [moksha.json](moksha.json). The generated Android dependencies in [build.gradle.kts](build.gradle.kts) use Moksha 0.12.0. The player requires Moksha commit `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible checkout that includes `SiteOptions.protectedMedia`, `Session.setAudioMuted` and muted renderer recovery. The numeric SDK version alone does not identify that change. Use the matching Moksha source checkout for the CLI, Android SDK export and TypeScript tools. Follow its [setup guide](https://github.com/nirvanacp/moksha/blob/develop/CONTRIBUTING.md) first. Set ANDROID_HOME and JAVA_HOME for the Android build. Set MOKSHA_HOME to the absolute root of that prepared checkout.

From this repository root run the following commands.

```sh
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet prepare .
node "$cli" applet check .
node "$cli" applet build .
```

Use only the standalone developer APK in `build/outputs/apk/standalone/developer/`. Its package is `app.moksha.a0fa3d40aff36fa2be290.dev`. Do not install over a differently signed app.

## Source map

[The page entry](page.ts) connects [collection reads](collection.ts) and [playback observations](playback.ts) to the [Compose screens](src/main/java/applet/). Keep playback on open.spotify.com and authentication on the visible site. A Connect mirror can advance without playing local audio. Require a local media clock for transport. Confirm before replacing a playing document.

## Verify a profile

Open the player and use Spotify's visible sign-in flow. Return to the profile picker and add a profile. The new player must start without the previous account. Switch back and check that only the original profile has its session. A profile number identifies a local browser slot. It does not prove Spotify account ownership.

See [Contributing](CONTRIBUTING.md), [project instructions](AGENTS.md) and [open checks](TODO.md).

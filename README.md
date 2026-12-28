# Spotify for Android

Browse Spotify as a guest, find a track on an album or narrow a podcast's episode list before opening the web player. The applet keeps the album filter when you visit the player and come back.

<p align="center">
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="230" alt="Welcome with Log in and Look around first below a wave illustration"></a>
  <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="230" alt="Guest Home with a search field and six illustrated shortcuts including Podcasts and Focus"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="230" alt="Search with category filters, optional live suggestions and a recent search with a Remove button"></a>
</p>

*Welcome, Home and Search in the Moksha theme. Android Layoutlib rendered the applet's screens with sample data. Tap an image for the full view.*

## Try it

- **Find a track.** Choose **Look around first**, open **Search** and select **Albums**. Search for *Kind of Blue*, open an edition and type *So What* in **Find a song or artist**. Tap the track to see its artist links or use **Share** to open the Android share sheet.
- **Find a podcast episode.** Tap **Podcasts** on guest Home to start a search. If you already have a Spotify show link, choose **Show or author link** in Search, paste it and tap **Load details**. Filter the loaded episodes by title. When Spotify supplies timestamped transcript lines, you can search those lines and choose a time to open in the player.
- **Choose what you send as you type.** By default, tap **Go** to search. If you enable live suggestions, the applet sends your text to Spotify after you type at least three characters and pause. Use **Remove** or **Clear all** to forget recent searches.

Open **Profile and appearance** to switch between the Moksha theme and Classic dark or change the text size. The applet saves both choices on this device.

## When Spotify opens

Spotify handles sign-in and playback. You can decline the protected media request and keep browsing. For protected playback, use Android System WebView. If you choose GeckoView for browsing, sign in separately there.

This is an early development build. The applet can show only the items it can identify on the current Spotify page. If search stalls, **Search in Spotify** lets you try the site. Check the prompt before continuing because reloading the player can interrupt playback. Library stays private until the applet can verify your Spotify account.

## For developers

The applet uses Kotlin and Jetpack Compose with separate Moksha browser profiles. The [website map](docs/site.md) records site observations. Compare the [product spec](SPEC.md) with [current support and open work](TODO.md) and [device observations](docs/verification.md).

## Build the default Dev APK

The manifest is [moksha.json](moksha.json). The generated Android dependencies in [build.gradle.kts](build.gradle.kts) use Moksha 0.12.0. The player relies on the protected media and mute support in Moksha commit `9b560305300e90a76c2c223e0f62852c1a3db2ba`, including `SiteOptions.protectedMedia`, `Session.setAudioMuted` and muted renderer recovery. The current applet also needs Moksha Settings, browser selection and generated browser trust assets. Check these capabilities when choosing a checkout. The SDK version alone is insufficient.

Use the matching Moksha source checkout for the CLI, Android SDK export and TypeScript tools. Follow its [setup guide](https://github.com/nirvanacp/moksha/blob/develop/CONTRIBUTING.md) first. Point `ANDROID_HOME` at the Android SDK and `JAVA_HOME` at JDK 17. Set `MOKSHA_HOME` to the absolute root of that prepared checkout.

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

The applet bundles the license notices for [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).

## Verify a profile

Open the player and use Spotify's visible sign-in flow. Return to the profile picker and add a profile. The new player must start without the previous account. Switch back and check that only the original profile has its session. A profile number identifies a local browser slot. It does not prove Spotify account ownership.

See [Contributing](CONTRIBUTING.md), [project instructions](AGENTS.md) and [open checks](TODO.md).

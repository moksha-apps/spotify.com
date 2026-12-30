# Spotify for Android

Browse Spotify as a guest or open your library after Spotify confirms who's signed in. Search for albums, explore artists and filter podcast episodes. **Playback and native changes to Spotify data are off.** You can prepare a change here and finish it on Spotify's own page.

<p align="center">
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="230" alt="Welcome with Log in and Look around first below a wave illustration"></a>
  <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="230" alt="Guest Home with a search field and six illustrated shortcuts including Podcasts and Focus"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="230" alt="Search with category filters, optional live suggestions and a recent search with a Remove button"></a>
</p>

*Earlier Android Layoutlib previews with sample data. The current Home and Search controls differ. Tap an image for the full view.*

## Try it

1. Choose **Look around first** on Welcome. If a saved profile opens instead, go straight to **Search**.
2. Type a query and press the keyboard **Search** key. Choose **Albums** in the results, open an album and tap **Find in this album** to filter by song or artist.
3. Hold a song or use **More** for linked artists, credits or **Share** when available. Tapping the song requests playback and normally reports that playing is off.
4. To find an episode, search and choose **Podcasts & Shows**. Open a show and use **Find in this list**. Open an episode for its description, chapters and searchable transcript when supplied. A timestamp can ask to open Spotify at that moment.

Search waits for submission by default. Only when Spotify confirms guest status does typing reveal **Suggest while I type**. If you opt in, the applet can send your edits to Spotify after you type at least three characters and pause. Signed-in searches require submission. You can remove individual recent entries or confirm **Clear**.

## When Spotify opens

One browser page reads lists and search results behind the Android screens. The other opens for sign-in and manual steps. Check the destination and account before continuing. Android can ask about protected media on a site visit. Granting permission cannot turn on native playback in this build. Changing browsers can require a separate login.

If **Home didn't load** appears, choose **Try again** or inspect Spotify's page. An offline retry waits for the connection and checks which page is still requested. If Search fails, try **Search again** or **Search on Spotify**. Signed-in visitors usually need to retype the words there. Closing the website can restore matching results.

Open **Your account** and **Settings** to change appearance, text size or motion. If Spotify cannot confirm the account, private lists stay hidden. Settings is also available during an account check.

## For developers

The applet uses Kotlin and Jetpack Compose with separate Moksha browser profiles. The [website map](docs/site.md) records site observations. Compare the [product spec](SPEC.md) with [current support and open work](TODO.md) and [device observations](docs/verification.md).

## Build the default Dev APK

The manifest is [moksha.json](moksha.json). The generated Android dependencies in [build.gradle.kts](build.gradle.kts) use Moksha 0.12.0. Use a matching source checkout with Moksha Settings, browser selection, browser trust assets, protected media support and browser mute. The SDK version alone does not establish compatibility.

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

[The page entry](page.ts) connects [account checks](account.ts), [search](search.ts), [collections](collection.ts) and [playback observations](playback.ts) to the [Compose screens](src/main/java/applet/). The [native playback switch](src/main/java/applet/Sound.kt) is off. The [page](actions.ts) and [native](src/main/java/applet/Actions.kt) lists of permitted Spotify changes are empty.

The applet bundles the license notices for [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).

## Verify a profile

A stored profile selects a local browser session. If the saved selection is missing, choose a profile even when only one is listed. For an authorized isolation check, compare a signed-in profile with a new one through **Your account**. The new profile should start signed out. After switching back, confirm that private rows appear only after Spotify identifies the original account again.

See [Contributing](CONTRIBUTING.md), [project instructions](AGENTS.md) and [open checks](TODO.md).

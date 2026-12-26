# Spotify for Android

Problem ID: spotify-android
Problem: Build a Spotify Android client on Moksha
Spirit animal: 🐋 Whale

Use Kotlin and Compose at the repository root with applet ID spotify.com. Limit the player to open.spotify.com and the visible sign-in flow to accounts.spotify.com. See the [observations and unknowns](website-map.md).

## First playable album

1. Build the untouched default Dev starter. Verify on an assigned emulator. Confirm the manifest, Android application ID and installed package before opening. Observe Android markup independently. Derive album title, art, artist, track identities, order and duration from the current album header and track rows. Require matching route and content. Keep partial pages until further rows arrive. Show distinct loading, unavailable, signed-out, empty and retry states.
2. Keep sign-in on the visible website. Use one isolated Moksha profile per account. Prove the current owner using the site's own profile link before private reads or actions. On proof loss or switch, hide private UI, pause local playback, retire subscriptions and media controls, discard drafts and old callbacks, then activate the other profile. Partition caches, route history, queue and artwork by profile. Check A, B, A and expired sign-in.
3. Keep one player document placed behind Compose. Navigate using real site links. Verify the same document and advancing playback through album, artist, Back and search. If the site requires touch, ads, protected media or unsupported controls, offer the visible player. Never fetch media, extract keys, fake visibility or recreate streams. If Android playback fails, record the exact supported alternative before claiming playback.
4. Derive mini-player and full player from the same observations. Interpolate elapsed time only during confirmed play. Reconcile on seek, track change, device change and resume. Cancel stale item callbacks. Test pause, previous, next, shuffle, repeat, volume, queue edits, automatic transitions and podcast speed. Keep unavailable actions disabled. Only expose Android media controls for supported local playback. Verify foreground service eligibility, focus loss, noisy route, lock screen, Bluetooth, headset and background permission. Pause on uncertainty. Do not duplicate browser media sessions or resume after user pause.

## Expand after the first journey works

* Keep Home, Search and Library as persistent tabs above a reachable mini-player. Restore scroll and Back per tab. Use stable occurrence keys, bounded image decoding and account-scoped caches. Measure first live content and repeat scroll frame times separately. Check large text, TalkBack, dark theme, touch targets and reduced motion.
* Add shelves, genre hubs, recommendations, search categories and detail pages. Verify rapid query changes and sparse results. Cover shows, episodes, transcripts, chapters, audiobook restrictions, lyrics, history, notifications, settings, profiles, following and sharing. Use visible site handoff for unsupported actions. Document each handoff and any missing native coverage.
* Add owner-checked commands for likes, saves, follows, playlists, folders and collaboration. Confirm effects from refreshed site state. Never replay an uncertain write. Exercise duplicates, changed permissions and account switches mid-command with synthetic data.
* Run type checking, applet checks and the default Dev build. Repeat emulator journeys after fixes. Verify a clean independent checkout. Obtain Opus code review and address accepted findings. Have Astra assess reusable guidance. Publish to develop only after verification, with unresolved device and entitlement limits explicit.

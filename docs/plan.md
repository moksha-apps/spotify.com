# Spotify for Android

Problem ID: spotify-android
Problem: Build a Spotify Android client on Moksha
Spirit animal: 🐋 Whale

Use Kotlin and Compose at the repository root with applet ID spotify.com. Limit the player to open.spotify.com. Use accounts.spotify.com and, if necessary, accounts.google.com only for visible sign-in. See the [observations and unknowns](website-map.md).

## First playable album

1. Build the untouched default Dev starter. Verify on an assigned emulator. Confirm the manifest, Android application ID and installed package before opening. Observe Android markup independently. Derive album title, art, artist, track identities, order and duration from the current album header and track rows. Require matching route and content. Keep partial pages until further rows arrive. Show distinct loading, unavailable, signed-out, empty and retry states.
2. Keep sign-in on the visible website. Use one isolated Moksha profile per account. Prove the current owner using the site's own profile link before private reads or actions. On proof loss or switch, hide private UI, pause local playback, retire subscriptions and media controls, discard drafts and old callbacks, then activate the other profile. Partition caches, route history, queue and artwork by profile. Check A, B, A and expired sign-in.
3. Keep one player document placed behind Compose. Navigate using real site links. Verify the same document and advancing playback through album, artist, Back and search. If the site requires touch, ads, protected media or unsupported controls, offer the visible player. Never fetch audio or video, extract keys, fake visibility or recreate streams. The developer approved public album covers from i.scdn.co only. Use a separate image request with no cookies, account data or redirects. Cache decoded images in profile memory only. If Android playback fails, record the exact supported alternative before claiming playback.
4. Derive mini-player and full player from the same observations. Interpolate elapsed time only during confirmed play. Reconcile on seek, track change, device change and resume. Cancel stale item callbacks. Test pause, previous, next, shuffle, repeat, volume, queue edits, automatic transitions and podcast speed. Keep unavailable actions disabled. Only expose Android media controls for supported local playback. Verify foreground service eligibility, focus loss, noisy route, lock screen, Bluetooth, headset and background permission. Pause on uncertainty. Do not duplicate browser media sessions or resume after user pause.

## Expand after the first journey works

* Keep Home, Search and Library as persistent tabs above a reachable mini-player. Restore scroll and Back per tab. Use stable occurrence keys, bounded image decoding and account-scoped caches. Measure first live content and repeat scroll frame times separately. Check large text, TalkBack, dark theme, touch targets and reduced motion.
* Add shelves, genre hubs, recommendations, search categories and detail pages. Verify rapid query changes and sparse results. Cover shows, episodes, transcripts, chapters, audiobook restrictions, lyrics, history, notifications, settings, profiles, following and sharing. Use visible site handoff for unsupported actions. Document each handoff and any missing native coverage.
* Add owner-checked commands for likes, saves, follows, playlists, folders and collaboration. Confirm effects from refreshed site state. Never replay an uncertain write. Exercise duplicates, changed permissions and account switches mid-command with synthetic data.
* Run type checking, applet checks and the default Dev build. Repeat emulator journeys after fixes. Verify a clean independent checkout. Obtain Opus code review and address accepted findings. Have Astra assess reusable guidance. Open a PR into develop only after verification, with unresolved device and entitlement limits explicit.

## Review decisions and order of work

These gates take precedence over the sequence above. Both Opus reviews found the same protected-media and lifecycle risks.

1. After the starter, compare the visible mobile site with a lazy desktop context. Check login, control availability and whether the emulator can decode an authorized track and episode. Start with a real tap on the visible site. A covered page requires a gesture. TOUCH routes input to the site and refuses applet commands. A visible sheet cannot fix a refused media permission. If Google rejects embedded sign-in, leave the refusal intact. Never impersonate another browser or transfer session data.
2. Check for a protected-media request. The applet browser has no handler for it. If observed, evaluate a separate, generic, opt-in platform change restricted to that resource and the active trusted player origin. Require consent and deny other resources. Verify refusal, navigation and teardown. Check emulator decoding separately.
3. Window stop invalidates proof and pauses WebView. Keep private feeds and commands off. Foreground playback is the initial limit until Spotify authorization and a supported runtime lifecycle are established. A foreground service alone cannot retain an Activity-owned browser. For authorized continuation, bind mediaPlayback service and Android MediaSession to a confirmed local item, owner, document and playback generation. Reject stale commands. Check browser focus handling before requesting focus. Revoke controls and clear notification on loss, switch, destruction or disconnect. Rotate and change theme. Reprove on return. Never infer hardware Bluetooth or manufacturer behavior from emulator keys.
4. Serialize document work. Finish a write before the newest pending navigation. Use openPath only with proof. Never reload automatically during play. Compare a separate browse context only if a single document fails continuity, checking memory and Connect takeover. For virtual lists, request the next visible window near its end, merge by collection and occurrence position, invalidate on reorder and stop on explicit end. Bound memory and test over 150 entries.
5. Persist a random 16-byte hex profile handle per slot. Refuse unsupported isolation. Flush after sign-in and key private storage by accountScope. Bound the wait for writes before switching. Block pending removals until removeProfile succeeds on next launch. Test changed ownership within a slot, cancellation and process death. Account tiers remain unconfirmed.

## Acceptance matrix

All rows start unverified on Android. Record signed-out, Free and Premium separately where available. A website handoff never counts as native coverage. Private rows and actions require current proof.

| Source and native goal | Check |
| --- | --- |
| Home, Browse, Search and artist | Restore scroll after Back. Check empty search, discography filters, concerts and podcast charts. |
| Album and player | Match item and advance 30 seconds. Confirm sound separately. Navigate for ten minutes across two automatic changes. Keep ads reachable and seeking disabled during restrictions. |
| Queue, lyrics, history and Connect | Add and move an entry, reconcile repeat and shuffle, seek across a lyric boundary and handle remote takeover or an empty device list. |
| Library, saves and follows | Filter, sort, switch layout and reload after a save. Check A, B, A during a write and playback, including previews and notifications. |
| Playlist, folder, collaboration and Blend | Create, rename, add duplicate, remove one occurrence, reorder and reload. Check read-only permissions without inviting anyone. |
| Shows, episodes and books | Check rating, resume, speed, transcript, chapters and locked content without purchase. |
| Profile, activity and sharing | Check followers, updates, incoming links and share target under the intended account. |
| Settings and item menus | Inspect quality, normalization, equalizer, Canvas, video, credits, radio and taste exclusion. Account management stays on site. No offline downloads. |
| Recovery and performance | Interrupt connectivity, kill the renderer and expire proof. Compare cold content, tap latency and missed frames on the same journey before and after changes. |

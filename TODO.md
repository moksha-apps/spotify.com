# Spotify tasks

The [specification](SPEC.md) defines the target. The [applet overview](README.md) explains how to try it. The implementation notes describe the code. Checkmarks record only the host checks and device observations below.

## In the applet

Available content and controls depend on the current Spotify page. Private lists and edits require proof of the current account.

### Entry, Home and Search

- On first use, Welcome draws the waves offline. Moksha Settings sits over the artwork. The introduction scrolls above a fixed footer with Log in and Look around first. Log in waits for the browser. Startup failure offers Reconnect and browser settings. An existing profile skips the new choice unless a decision is still pending.
- The bottom bar has Home, Search, Library and Create. Setup checks account identity, Library rows and a matching player clock separately. The applet explains cookie choices, offers, session expiry and optional protected playback.
- Guest Home and Browse all use illustrated two-column grids. Podcasts on Home selects Podcasts & Shows. Browse all starts an All search and includes public genre links when available.
- Home takes up to six links from Home or Quick access. It keeps shelves in site order and offers See all and filters for Music, Podcasts and Audiobooks. More opens shortcuts to Spotify Home, What's new, Recents, Browse and Concerts.
- Updates, recent plays, profile links, followers and following require current account proof. Concert filters use artist, date and city or venue. Listings include venue and time when available.
- Search offers All, Albums, Songs, Podcasts & Shows, Artists, Playlists, Episodes, Audiobooks, Profiles and Genres & moods before submission. After four seconds on a slow desktop search, the user can choose Try mobile search to retry in the browse window without replacing the player.
- Live suggestions require opt-in, at least three characters and a pause. Search keeps up to ten submitted terms in memory with Remove and Clear all. Backgrounding or visiting Spotify clears the history.
- The submitted query survives a site visit. The reader uses the visible term to distinguish a query such as "artist" from a category. It recognizes matching filters without an All chip and checks each row's type in mixed mobile results for a specific category. For Podcasts & Shows on a mixed page, it requires that filter and accepts only identified shows. Unreadable links lead to View results on the existing page. An empty result requires a site message naming the query.

### Collections and changes

- Tapping or holding a collection card opens item options. The applet marks labeled explicit and unavailable tracks, offers another search for unavailable items and follows verified artist and album links.
- More in Library offers Your Library, Liked Songs, Your Episodes and Queue. Without account proof, Library hides private rows and offers Search or a visit to Spotify.
- Library searches loaded names, albums and creators. It offers type and ownership filters, a reset, four layouts and session pins with Undo. Sort options include site order, name, creator and available album, date and duration fields.
- During a disconnect, Library keeps one read-only list and available covers in memory while the page proves the account. Loss of proof clears the list. Folder and subfolder links open in Spotify.
- Playlists show the available cover, title, creator, visibility, track count and duration. Show current item targets a marked row in the filtered collection.
- The Page actions menu lists visible controls for likes, saves, pins, follows, notifications, taste, hiding and episode status for the identified item. Undo requires an available inverse. The applet checks private session changes against the switch in the account menu.
- Playlist visibility and collaborator changes require a verified owner and target. Inline Add, single removal and adjacent moves require complete playlist order and reject ambiguous duplicates.
- Queue separates labeled groups. It checks additions, adjacent moves, removals and clearing against the complete manual queue and resulting order.
- A batch can include up to 20 matching likes, saves or episode changes. The applet records a receipt key for the account before input and checks each result. Users can stop between items. Lost proof or an uncertain change stops the batch. Uncertain receipts allow review without replay.
- Name edits require an identified display name or playlist editor. The applet checks the input and updated heading for a name-only save. Combined forms stay as drafts for review in Spotify.

### Artists, spoken audio and player

- Albums support filtering, sorting, enlarged covers and public link sharing. A current track marker requires account proof, a visible player link and one matching occurrence in the complete album before filtering. The jump keeps the selected order and asks before clearing a filter that hides the track.
- The artist reader looks for named sections with popular tracks, releases, appearances, related artists and biographies. Navigation keeps up to six return points through artists and albums.
- Search accepts show and author links. Show details include available descriptions, ratings, episode dates and durations. Episodes support filtering and sorting. Back restores the filter and position.
- The episode reader accepts up to 48 searchable transcript links of up to 160 characters each and up to 100 linked chapters within a shared size limit. On return it reads the Transcript or Chapters panel the user selected in Spotify for the same episode. Opening a timestamp requires confirmation.
- The book reader accepts up to 32 linked books or 100 chapters per page within the size limit. After the user expands a list in Spotify, the reader checks the title, address and earlier rows before accepting more chapters. It offers title filtering, up to six return points and confirmation before opening a chapter. A sample, preview or trailer label requires a single enabled header control.
- Library reads a labeled chapter progress bar on the verified account's open book page. Completed requires a separate completion label. Spotify stores the position.
- The player bar and Setup share the latest foreground reading. The expanded player offers artwork, pause, seek, labeled skips, shuffle, repeat, episode speeds and a cancellable episode sleep timer. Native transport requires current account proof, one visible player item and one matching local media clock. Matching clocks cannot confirm audible output.
- The player checks visible English labels in Spotify’s player and device picker for Connect, Cast, a pending connection, failure or timeout. A browser remote connection alone leaves the protocol unspecified. The applet shows only the status. Device names stay on the page.
- A remote, uncertain or failed connection blocks native transport and cancels the applet timer when observed. A retained media clock stays blocked after the label disappears. Recovery needs a replacement clock or a fresh This device indication with a matching clock. The applet discards stale commands and offers the Spotify player for review.
- Moksha is the default theme. The applet saves the theme choice, including Classic dark, and text size on the device. Both themes use bundled Zen Maru Gothic in three weights for text and IBM Plex Mono for section labels. Android supplies missing glyphs. Searchable settings include the applet version, a confirmation before clearing the in-memory cover cache and a count of freed bytes.

## What Spotify handles

- Spotify handles login, account recovery, passwords, plans, payments and sign-out. The applet confirms the visit for sign-out. The user still selects Log out on Spotify.
- Create explains Playlist, Blend and Folder, then asks before opening Your Library. Choosing Playlist on Spotify can create a list immediately. Invitations and folder moves stay on the site.
- Spotify's menus handle radio, credits, reporting, recent item removal and playlist selection where available. The applet opens the event on Spotify for ticket sellers. A listing alone cannot establish availability.
- Spotify controls access, playback, resume, purchases, lyrics and device selection. The applet uses WebView for protected media and browser mute. GeckoView has a separate browser session.
- The applet points to the device menu or volume slider only when it finds a unique enabled control with a matching label. Open Spotify player returns to the same page. The user chooses a device or changes volume there. The applet never retries a transfer.
- Searchable settings point to Spotify for account, privacy, audio and notification preferences. Device appearance, text size, browser settings and cover clearing stay in the applet.

## Recorded host checks

- [x] ✅ All 83 Node tests passed. Synthetic cases included account changes, stale rows, duplicate occurrences, commands and receipts, events, search routes and filters, player identity and media clocks.
- [x] ✅ Synthetic player checks covered Connect and Cast labels, conflicting outputs, pending and failed transfers, timeouts, hidden or duplicate controls and loss of account proof. Remote results omitted device names. Old commands failed after transfer, and a hidden player skipped remote pause.
- [x] ✅ Transcript fixtures accepted a chapter and a line at the same time and rejected other episodes, ambiguous sections and repeated or decreasing times. Tests covered selected panels, expanded chapter lists and size limits. Book fixtures distinguished a full bar from completion and rejected stale links and conflicting progress.
- [x] ✅ JVM checks passed for album order, filtered positions, duplicate recordings, incomplete lists, category matching and the first-visit decision for existing profiles, pending choices and startup failures. Output checks covered the status codes that block transport and the separate hints for device and volume controls.
- [x] ✅ Strict TypeScript checks, applet preparation, applet checks and the default Dev build passed. Lint reported 13 warnings and no errors.
- [x] ✅ The Dev APK signature verified. Its DEX contained `LicenseNoticesKt`. The browser trust file, applet script, platform Reader in `res/raw/moksha_reader.js`, four fonts and two font notices matched their respective sources.
- [x] ✅ Android Studio's host render of the [Search preview](docs/screenshots/search.png) at `03f0f90` matched the README image byte for byte. The preview uses sample data. The four new filters lie beyond the visible part of the horizontal row.

## Samsung startup

Each signed Dev v0 build had one cold launch after an in-place update. The protected activity reached the foreground in both runs.

- [x] ✅ At `03f0f90`, `am start -W` reported 1,946 ms to first display. Android flagged 26 of 30 frames as janky over ten seconds.
- [x] ✅ At `79b5ebe`, first display took 2,263 ms. Android flagged 21 of 34 frames as janky over ten seconds.

Both builds were debuggable and network conditions varied. These observations cannot establish a performance change. The latest check read no user content and did not test playback or device transfer.

## Earlier device observations

- [x] ✅ An earlier WebView emulator build showed guest shortcuts, a locked Library, Create cancellation, theme switching and settings. GeckoView required an unavailable Dev companion. A guest Jazz search timed out.
- [x] ✅ Guest Home identified cookie choices. In a Samsung guest check, native search timed out. Spotify showed results for "Science podcasts". Returning kept the full query and offered the site results and Podcasts & Shows filter.
- [x] ✅ [Android WebView](docs/verification.md#android-webview-signed-in) showed sign-in, protected media consent, an isolated second profile and advancing song and podcast timers. The top document exposed no media element. Speaker output remains unverified.
- [x] ✅ Earlier builds showed [album tracks and an enlarged cover](docs/verification.md#album-covers-and-player-visits-on-android-11), [linked artist releases](docs/verification.md#samsung-public-artist-lookup) and [11 episodes filtered to three](docs/verification.md#samsung-on-0b9ac61-and-be33fc2). Songs timed out on that last build. [Missing mobile account proof](docs/verification.md#samsung-on-b6784f3) kept private rows hidden.

## Remaining implementation and decisions

### Entry, Home and discovery

- [ ] Resolve the single-account target against the existing isolated browser profiles. Identify mobile account layouts beyond a unique visible widget profile or its explicitly linked menu without weakening account proof.
- [ ] Identify frequent destinations separately from ordinary Home links. Check which shelves identify personal mixes, new releases, new episodes and artist suggestions. Add friend discovery and listening activity with privacy controls.
- [ ] Distinguish a failed ticket handoff from an unavailable listing and restore the event and filters on return from a seller.

### Menus, Library and playlists

- [ ] Make track, search and collection menus consistent. Bind overflow actions to a unique target for radio, credits, sharing, adding a release to a queue or playlist, reports and removal from recents. Distinguish hiding an artist from excluding an item from taste.
- [ ] Add recent-use and custom Library order. Confirm how to unpin each item type and whether a four-pin limit applies. Define empty Liked Songs guidance, playback and bulk removal of likes.
- [ ] For offline reading across restarts, require encrypted storage and fresh account proof. Show list and cover storage separately, confirm clearing and report the resulting space. Keep audio downloads out of scope.
- [ ] Add creation screens for playlists, nested folders and Blends. Confirm folder deletion and moves. Show a daily Blend's shared song and taste match. Review invitations and role menus for named people and check the proposed seven-day expiry.
- [ ] Add playlist play, shuffle and queue actions for an identified list. Support duplicate review, multi-selection, bulk removal and drag ordering with complete occurrence identity. Confirm duplicate removal and restore selection with an explanation after refused edits.
- [ ] Add playlist description and artwork editing, moves and confirmed deletion. Support copying another person's list and reporting it through Spotify. Check the proposed 90-day recovery period.

### Albums, spoken audio and playback

- [ ] Handle repeated recordings only when Spotify identifies the active occurrence. Keep the active row visible through collection filtering and playback changes. Add advance saves for upcoming releases.
- [ ] Support show hiding and reporting, follow prompts and episode alert consent. Distinguish unavailable transcripts from unreadable ones. Support transcripts without usable timestamp links where Spotify permits it.
- [ ] Support pagination beyond the current chapter window, button-only chapters and author pages without a named Audiobooks section. Verify the book and chapter before navigation.
- [ ] Add player save, lyrics, song background and allowance messaging. Check the monthly lyrics limit. Require current local output before offering native resume or Android media controls. Detect ad breaks even when Spotify keeps the previous item visible.
- [ ] Map additional output labels and layouts only after observing them in Spotify. Keep unknown destinations unconfirmed. Extend spoken controls to supported book chapters.
- [ ] Distinguish missing playlists, offline lists, empty pages and changed layouts. Give separate recovery steps for denied or unsupported protected audio, startup failure, ads and unavailable tracks.

### Profiles and preferences

- [ ] Add profile preview and photo editing, monthly top artists and tracks, public playlists, routes to followers, blocking and unblocking. Check whether private sessions last six hours.
- [ ] Map supported language, autoplay, crossfade duration, silence skipping, moving covers and interruption settings. Separate listening visibility, recent artists, default playlist privacy, explicit content, hidden artists, blocked people and taste exclusions.
- [ ] Check quality by network, normalization and volume level. Where supported, offer equalizer presets, six bands and reset with accurate state.
- [ ] Add supported compact layout, play counts, lyric screen wake, motion, update access, lock-screen controls and artist, podcast, playlist and concert notification choices.

## Device checks still needed

### Startup and navigation

- [ ] Check Welcome, guest entry, login handoff, rotation and startup failure. Check the new artwork, tile actions, More menu, large text, font fallback and screen reader labels in both themes.
- [ ] Check theme and text size after restart and profile changes. Switch browsers with a compatible installation. Compare signed-out, Free and Premium behavior where available. Verify consent refusal, dismissal and later recovery separately.
- [ ] With a build that includes the offline license viewer, open Licenses in Moksha Settings offline and scroll to the end of both font notices.
- [ ] Repeat profile switching after sign-in, process death, rotation and an interrupted page load. Verify that search history, cover cache and private rows never cross accounts.
- [ ] Check live Home shelves, account recovery, signed-out Library and cancellation of each Create choice. Check Recents, profiles, followers, concert date and venue combinations and return to the same event.

### Search and details

- [ ] Scroll the filter row to Episodes, Audiobooks, Profiles and Genres & moods. Check that each is reachable and selectable in both themes with large text and TalkBack.
- [ ] Diagnose the initial native timeout. Try mobile search before and after timeout without replacing the player. Interrupt a retry and check that late results cannot replace the current query.
- [ ] Check every category on desktop and mobile layouts. Search for a category name as text. Return from a mixed page with Podcasts & Shows and no All chip. Verify the submitted term, the result types and View results when links are missing. Check Songs with the markup added after `be33fc2`.
- [ ] Check live suggestion consent, individual removal, Clear all and Back. Verify a no-results message that names the query. Unusual terms can produce approximate matches.
- [ ] Repeat [search after a player visit](docs/verification.md#search-after-a-player-visit) with and without playback. Check the existing document, a confirmed reload and cancellation. Verify scroll restoration, an interrupted load and renderer recovery after Playback disabled.
- [ ] Exercise rapid edits, late rows, cancellation and a changed query during the return read. Earlier checks rejected a [changed category](docs/verification.md#search-return-on-89a446a) and a [changed term](docs/verification.md#early-handoff-on-6d83956). Check rows first observed after a route change, including the 30-row boundary.
- [ ] Repeat the five-track album journey on long albums and duplicate tracks. Check that a unique current track stays marked after sorting. Hide it with a filter and try both clearing and keeping the filter. Verify that duplicate matches, incomplete lists and loss of account proof suppress the marker. Check track changes and return from the player.
- [ ] Check that Player preserves the current document, Open album warns before replacing it and Cancel leaves playback untouched. Check the filter and keyboard on return. Inspect album and track share previews without sending. Earlier checks reached Cancel.
- [ ] Check artist identity and sections on initial and delayed renders, another locale and a long discography. Open a release and check the artist, filter and scroll position after Back.
- [ ] Check show metadata, episode titles, sorting, incoming links and resume. Check separate Transcript and Chapters tabs, a delayed panel, a switch to another episode and an episode without a transcript. Check the first and last chapter and transcript timestamps against the player. Verify cancellation and the episode, position and playing state on return.
- [ ] Follow an author to a book and back. Expand the list in Spotify and check linked chapters beyond the first 48 on return. Verify filter and scroll restoration, sample labels and locked chapters without a purchase. Check incomplete and completed chapters after reopening and after disconnection, proof loss or a profile change.

### Private lists and edits

- [ ] Check mobile account proof, all four layouts, creator and ownership filters, pins, Undo, nested folders and queue sections. Disconnect while reading a saved list and confirm that switching accounts hides it on reconnect.
- [ ] With controlled data, verify both directions of each offered command, including private session, collaborator changes and playlist metadata. Check duplicate entries after reload, stopping a batch, rejected edits and delayed replies across an account change.
- [ ] Interrupt after dispatch, restart, switch accounts and return to the original account. Inspect uncertain receipts without replay. Check editor identity, draft review, invalid names and extra privacy confirmations.

### Playback and performance

- [ ] Verify 30 seconds of audible local playback and two transitions over ten minutes of navigation. Compare pause and seek with the actual output.
- [ ] Compare the player bar, expanded player and Setup with Spotify’s active device on Connect and Cast. Confirm that a mirrored clock cannot enable local controls. Check picker and volume hints against visible enabled controls. Confirm that opening Spotify preserves the page and leaves the choice to the user.
- [ ] Observe a pending transfer, failure and timeout on a controlled account. Check the timer, lost proof, a retained clock, return to this device and a profile change. Verify that no command repeats and that device names stay out of the applet and diagnostics.
- [ ] Check 15-second skips, episode speed, shuffle, repeat, timer expiry and cancellation, automatic advance and device transfer. Verify the player bar across tabs, ads, interruptions, mute and explicit restore, backgrounding, headset use and the lock screen.
- [ ] Repeat the same cold launch and scrolling journey before and after the changes under comparable conditions. Record first display, time to first live content and janky frames separately. Check blank frames on first launch and reconnect.
- [ ] Repeat the [filtered album baseline](docs/verification.md#filter-return-and-frame-baseline) and [second frame run](docs/verification.md#album-covers-and-player-visits-on-android-11). Separate opening and closing the player. Isolate sheet animation and browser drawing before attributing the higher counts on `0e31c89`.
- [ ] Check cache bytes before and after clearing. Interrupt cover loading during fast scrolling and confirm that cancellation releases a slot and a transient failure gets one delayed retry. DNS resolution can outlast the socket deadline.

# Spotify tasks

The [specification](SPEC.md) describes the target. The [applet overview](README.md) shows how to start. The lists below distinguish what the code offers, what Spotify handles and what has been observed. Site content and controls depend on the current page. Private lists and edits require proof of the current account.

## In the applet

### Entry, Home and Search

- [x] ✅ Offer Log in, Look around first and Moksha Settings on first use. Keep the actions below the scrollable wave illustration. Use Zen Maru Gothic in three weights and IBM Plex Mono for small labels. Wait for the browser before enabling login. Offer Reconnect and browser settings after startup failure.
- [x] ✅ Keep Home, Search, Library and Create in the bottom bar. Show separate setup checks for account identity, loaded Library rows and a matching player clock. Explain cookie choices, offers, session expiry and optional protected playback separately.
- [x] ✅ Show illustrated two-column topic grids on guest Home and in Browse all. Keep extra Home and Library shortcuts behind More. On Home, Podcasts selects Podcasts & Shows. Browse all starts an All search. Show public genre links when Spotify provides them.
- [x] ✅ Show up to six links from Home or Quick access, horizontal shelves in site order, See all and Music, Podcasts and Audiobooks filters. Under More, offer Spotify Home, What's new, Recents, Browse and Concerts.
- [x] ✅ Read loaded updates, recent plays, profile links, followers and following under account proof. Filter loaded concerts by artist, date and city or venue. Show available venue and time before opening the event.
- [x] ✅ Offer All, Albums, Songs, Podcasts & Shows, Artists, Playlists, Episodes, Audiobooks, Profiles and Genres & moods before searching. Filter mixed mobile results by verified type. Offer Try mobile search after four seconds on a slow desktop search without replacing the player.
- [x] ✅ Ask before enabling live suggestions. Send the query after at least three characters and a pause. Keep up to ten submitted terms in memory. Offer Remove and Clear all. Clear recent terms on backgrounding or a website visit.
- [x] ✅ Keep the submitted query on return. Use the visible search term to disambiguate category names. Recognize matching site filters without an All chip. Accept only identified shows when a mixed mobile page offers Podcasts & Shows for a show search. If links cannot be read, offer View results on the existing page. Require an explicit message naming the query before showing no results.

### Collections and changes

- [x] ✅ Open item options by tap or long press on collection cards. Mark explicit and unavailable tracks when labeled. Offer another search for unavailable collection items and follow verified artist and album links.
- [x] ✅ Offer Your Library, Liked Songs, Your Episodes and Queue under More in Library. Without account proof, keep private rows hidden and offer Search or a visit to Spotify.
- [x] ✅ Search loaded rows by name, album or creator. Filter by type or ownership, clear the selection, choose four layouts and pin or unpin for the session with Undo. Offer site order, name, creator and available album, date and duration fields.
- [x] ✅ Keep one read-only list and available covers in memory during a disconnect while the page still proves the account. Clear the list on loss of proof. Follow folder and subfolder links through Spotify.
- [x] ✅ Show available playlist cover, title, creator, visibility, track count and duration. Offer Show current item for a marked row in the filtered collection.
- [x] ✅ In Page actions, review visible, item-specific controls for likes, saves, pins, follows, notifications, taste, hiding and episode status. Offer Undo only with an available inverse. Check private session changes against the account menu switch.
- [x] ✅ Verify the owner and target before offering playlist visibility or collaborator changes. For inline Add, single removal and adjacent moves, require the complete playlist order and reject ambiguous duplicates.
- [x] ✅ Separate labeled queue groups. Confirm additions, adjacent moves, removals and clearing against the complete manual queue and resulting order.
- [x] ✅ Review up to 20 matching likes, saves or episode changes. Check each result separately and stop on lost proof or an uncertain change. Allow stopping between items. Store the receipt key under the account before input and review uncertain changes without replay.
- [x] ✅ Review a display name or playlist name in an identified editor. Check the input and updated heading for a name-only save. Leave combined forms as drafts for review in Spotify.

### Artists, spoken audio and player

- [x] ✅ Filter album tracks, change order, enlarge covers and share public links. Mark a unique current track from a verified account's visible player link. Offer a jump in the selected order or an explicit choice to clear a filter hiding the track. Read popular tracks, releases, appearances, related artists and biographies from named sections. Keep up to six return points through artists and albums.
- [x] ✅ Accept show and author links. Show available descriptions, ratings, episode dates and durations. Filter or sort loaded episodes and preserve the filter and position on Back.
- [x] ✅ Search up to 48 linked transcript lines of up to 160 characters each and list up to 100 linked chapters within the shared size limit. After a Spotify visit, read the selected Transcript or Chapters panel for the same episode. Ask before opening a timestamp.
- [x] ✅ Browse up to 32 linked books or 100 chapters per page within the size limit. Refresh expanded lists on return when the title, address and earlier rows match. Filter titles, keep up to six return points and confirm before opening a chapter. Label samples, previews or trailers only for a single enabled header control.
- [x] ✅ In Library, read a labeled chapter progress bar on the verified account's open book page. Require a separate completion label for Completed. Leave position storage to Spotify.
- [x] ✅ Expand the player bar. Require an identified item and one matching media clock for native transport. Offer available artwork, pause, seek, labeled skips, shuffle, repeat, episode speeds and a cancellable episode sleep timer. Explain unconfirmed commands and offer the Spotify player.
- [x] ✅ Default to the Moksha theme and remember a switch to Classic dark. Save text size on the device. Search settings, show the applet version and confirm clearing the in-memory cover cache. Report freed cover bytes.

## What Spotify handles

- Spotify handles login, account recovery, passwords, plans, payments and sign-out. The applet confirms the visit for sign-out. The user still selects Log out on Spotify.
- Create explains Playlist, Blend and Folder, then asks before opening Your Library. Choosing Playlist on Spotify can create a list immediately. Invitations and folder moves stay on the site.
- Spotify's menus handle radio, credits, reporting, recent item removal and playlist selection where available. The applet opens the event on Spotify for ticket sellers. A listing alone cannot establish availability.
- Spotify controls access, playback, resume, purchases, lyrics and device selection. The applet uses WebView for protected media and browser mute. GeckoView has a separate browser session.
- Searchable settings point to Spotify for account, privacy, audio and notification preferences. Device appearance, text size, browser settings and cover clearing stay in the applet.

## Recorded host checks

- [x] ✅ All 74 Node tests passed, including direct filters, player identity, selected tabs, long chapter lists and size limits. JVM checks cover album sorting and reveal, duplicate recordings, filter matching, first launch, existing profiles, a pending choice and startup failure. Strict TypeScript, applet prepare and check and the default Dev build passed. Lint reported 13 warnings and no errors.
- [x] ✅ The Dev APK signature verified and its DEX contains the LicenseNoticesKt class. The browser trust file, both Reader scripts, four fonts and two font notices matched the source bytes. The [screenshots](README.md) are Android Layoutlib renders with sample data. Device checks remain open.
- [x] ✅ Synthetic pages cover account changes, stale rows, duplicate occurrences, commands and receipts, events, search filters and media clocks. Transcript cases allow a chapter and a line at the same time and reject other episodes, ambiguous sections and repeated or decreasing times. Book cases distinguish a full bar from completion and reject stale links and conflicting progress.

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
- [ ] Add player save, lyrics, song background and allowance messaging. Check the monthly lyrics limit. Require current local output before offering native resume or Android media controls. Retire stale controls on transfer, ads, backgrounding, profile switches and proof loss.
- [ ] Identify Connect and Cast output, volume and transfer failure. Explain timeouts without treating a remote clock as local audio. Extend spoken controls to supported book chapters.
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

- [ ] Diagnose the first native timeout separately from the successful website handoff. Try mobile search before and after timeout. Check direct filters on both layouts, including a site filter without links, late results and an interrupted retry. Check every category, live suggestions, individual removal, Clear all and Back. Verify Songs with the markup added after `be33fc2`. Check an explicit no-results message because unusual terms can produce approximate matches.
- [ ] Repeat [search after a player visit](docs/verification.md#search-after-a-player-visit) with and without playback. Check the existing document, a confirmed reload and cancellation. Verify scroll restoration, an interrupted load and renderer recovery after Playback disabled.
- [ ] Exercise rapid edits, late rows, cancellation and a changed query during the return read. Earlier checks rejected a [changed category](docs/verification.md#search-return-on-89a446a) and a [changed term](docs/verification.md#early-handoff-on-6d83956). Check rows first observed after a route change, including the 30-row boundary.
- [ ] Repeat the five-track album journey on long albums and duplicate tracks. Verify current track changes, sorting, reveal after filtering, proof loss and return from the player. Check that Player preserves the current document, Open album warns before replacing it and Cancel leaves playback untouched. Check the filter and keyboard on return. Inspect album and track share previews without sending. Earlier checks reached Cancel.
- [ ] Check artist identity and sections on initial and delayed renders, another locale and a long discography. Open a release and check the artist, filter and scroll position after Back.
- [ ] Check show metadata, episode titles, sorting, incoming links and resume. Check separate Transcript and Chapters tabs, a delayed panel, a switch to another episode and an episode without a transcript. Check the first and last chapter and transcript timestamps against the player. Verify cancellation and the episode, position and playing state on return.
- [ ] Follow an author to a book and back. Expand the list in Spotify and check linked chapters beyond the first 48 on return. Verify filter and scroll restoration, sample labels and locked chapters without a purchase. Check incomplete and completed chapters after reopening and after disconnection, proof loss or a profile change.

### Private lists and edits

- [ ] Check mobile account proof, all four layouts, creator and ownership filters, pins, Undo, nested folders and queue sections. Disconnect while reading a saved list and confirm that switching accounts hides it on reconnect.
- [ ] With controlled data, verify both directions of each offered command, including private session, collaborator changes and playlist metadata. Check duplicate entries after reload, stopping a batch, rejected edits and delayed replies across an account change.
- [ ] Interrupt after dispatch, restart, switch accounts and return to the original account. Inspect uncertain receipts without replay. Check editor identity, draft review, invalid names and extra privacy confirmations.

### Playback and performance

- [ ] Verify 30 seconds of audible local playback and two transitions over ten minutes of navigation. Compare pause and seek with the actual output. Verify that a Connect mirror cannot receive local controls.
- [ ] Check 15-second skips, episode speed, shuffle, repeat, timer expiry and cancellation, automatic advance and device transfer. Verify the player bar across tabs, ads, interruptions, mute and explicit restore, backgrounding, headset use and the lock screen.
- [ ] Measure the same startup, first live content and scrolling journey before and after the changes. No matched measurement exists for the current build. Check blank frames on first launch and reconnect.
- [ ] Repeat the [filtered album baseline](docs/verification.md#filter-return-and-frame-baseline) and [second frame run](docs/verification.md#album-covers-and-player-visits-on-android-11). Separate opening and closing the player. Isolate sheet animation and browser drawing before attributing the higher counts on `0e31c89`.
- [ ] Check cache bytes before and after clearing. Interrupt cover loading during fast scrolling and confirm that cancellation releases a slot and a transient failure gets one delayed retry. DNS resolution can outlast the socket deadline.

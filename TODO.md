# Spotify tasks

The [product specification](SPEC.md) describes target behavior. Native controls depend on the current Spotify page, account proof and available site controls. A website visit does not verify a native feature.

## Implemented in the applet

- [x] ✅ Add Moksha as the default appearance and a persisted Classic dark choice. Keep text size and Moksha Settings available without signing in.
- [x] ✅ Show Log in, Look around first and Moksha Settings on the welcome screen. Wait for a ready browser before offering login. JVM checks cover first launch, upgrades with an existing profile, a pending choice and startup failure.
- [x] ✅ Keep welcome actions below the scrollable wave illustration and text. The Dev APK includes Zen Maru Gothic at three weights, IBM Plex Mono Regular and both font licenses.
- [x] ✅ Build the default Dev APK and compare the generated browser trust file with the packaged bytes.
- [x] ✅ Verify the guest topic shortcuts, locked Library, Create cancellation, theme switch and settings entry on an earlier emulator build. WebView was active. GeckoView required the missing Dev companion.
- [x] ✅ Show six available quick links, horizontal Home shelves, topic filters and full shelf views. Fall back to search shortcuts when the site has no usable rows.
- [x] ✅ Keep search and topic shortcuts on guest Home. Explain offers, cookie choices and optional protected playback separately. Browse public linked genres when the signed-out page exposes them.
- [x] ✅ Preserve the submitted search across a website visit. Accept a matching Podcasts & Shows filter without an All chip. Reopen that page without reloading when links are missing.
- [x] ✅ Confirm guest Home’s cookie prompt and the Samsung guest search handoff. After native search timed out, Spotify showed results for “Science podcasts”. Return preserved the full query and offered the matching results and Podcasts & Shows filter.
- [x] ✅ Offer live suggestions after three characters and a pause, with session consent. Keep only submitted terms in recents. Allow individual removal and Clear all. Clear recents on backgrounding and site visits.
- [x] ✅ Recognize a visible no-results message naming the exact query. Treat missing rows and timeouts as unconfirmed.
- [x] ✅ Add Spotify setup with separate checks for account proof, loaded Library rows and a matching player clock. Offer reconnect on an explicit session-expiry notice and confirm before opening Spotify to log out. Spotify performs sign-in and sign-out.
- [x] ✅ Offer another search for unavailable titles and link to the artist or album when Spotify supplies a verified link.
- [x] ✅ Render verified recent plays, updates, profiles, followers and following on Home after a site visit. Read the current profile link only under independent account proof.
- [x] ✅ Read concert links on Spotify concert pages. Filter the loaded events by artist, venue and date. Show available time and venue before the ticket handoff.
- [x] ✅ Search loaded Library items by name, release or creator. Offer type and ownership filters, four layouts, session pins with Undo and sorting by name, creator, album, duration or date.
- [x] ✅ Read the loaded list and cached covers in memory during a disconnect while the document still proves the account. Keep one read-only list for the current session and clear it on proof loss.
- [x] ✅ Follow linked folders and subfolders. Read named collaborators on playlist pages. Require the owner and an unambiguous member for direct role changes.
- [x] ✅ In Page actions, review up to 20 matching likes, saves or episode changes. Stop between items, on lost proof or at the first unconfirmed change. Review each receipt independently.
- [x] ✅ Show available playlist artwork, title, creator, summary and current row. Jump to the playing item and follow linked artists and albums.
- [x] ✅ Offer Page actions and item management for a verified account. Confirm recognized save, like, pin, follow, taste, hide, episode and alert changes. Offer Undo only for an available inverse.
- [x] ✅ Require matching owner, playlist header and complete order for inline Add, single removal and adjacent moves. Refuse duplicate recordings and incomplete lists. Gate visibility changes on ownership. Exclude recommendations when the playlist grid is missing.
- [x] ✅ Separate labeled queue groups. Check the full manual queue for add, move, remove and clear. Require confirmation and the resulting order.
- [x] ✅ Let the verified owner review a new playlist or profile name when the open Spotify form identifies that item. For name-only forms, check the accepted text before Save and the updated heading after closing. Combined forms receive only a draft for review in Spotify.
- [x] ✅ Save the receipt key under the verified account before input. Check uncertain changes after reopening. Review without sending another command.
- [x] ✅ Add public item sharing, album art enlargement, track ordering, artist releases, episode search and episode sorting.
- [x] ✅ Read public artist biographies, appearances and similar artists in named sections. Keep up to six return points through related artists and albums.
- [x] ✅ Show available descriptions, show ratings and episode dates and durations. Preserve episode filters and scroll on Back.
- [x] ✅ The Dev build for 7386af1c includes search across up to 48 loaded podcast transcript lines, each limited to 160 characters. The applet lists chapter jumps separately and asks before opening a timestamp in Spotify.
- [x] ✅ All 59 host tests passed on 7386af1c. Synthetic episodes verified that a chapter and a transcript line can share a timestamp. The reader ignores links to other episodes and rejects ambiguous transcript sections and repeated or decreasing times.
- [x] ✅ Follow public author links and browse up to 32 linked books or 48 chapters per page. Filter loaded titles and keep up to six return points. Ask before opening a chapter in Spotify.
- [x] ✅ Show a sample, preview or trailer label only for a single enabled control in the book header. Spotify handles playback, access and purchases.
- [x] ✅ In Library, show chapter progress from a labeled bar on the verified account's open book page. Require a completion label before showing Completed. Synthetic checks cover changed accounts, conflicting progress, stale chapter links and the distinction between a full bar and completion.
- [x] ✅ Require an item link and a single matching media clock for in-app controls. Offer pause, labeled skips and a cancellable episode sleep timer. Synthetic checks cover seek, episode speed, shuffle, repeat and rejection of mismatched clocks. Audible output still needs separate verification.
- [x] ✅ Start or end a private session only through a state-labeled switch in the current account menu. Confirm the opposite state before reporting success.
- [x] ✅ Add searchable settings, separate Spotify preferences from device controls and confirm clearing the memory cover cache.
- [x] ✅ Run synthetic owner, guest, stale-row, duplicate, command evidence, event, search and playback cases with `node --test *.test.mjs`.

## Remaining implementation

### Account, Home and discovery

- [ ] Identify signed-in mobile layouts with stable proof beyond a unique visible widget profile or its explicitly controlled Profile menu. Keep private rows hidden when no link can be verified.
- [ ] Add friend activity and Blend details when a named panel identifies the person, shared song and taste match. Verify whether invitations expire after seven days and private sessions after six hours.
- [ ] Add event seller failure and return states. Spotify handles external seller links. Do not treat an event listing as ticket availability.

### Items, Library and playlists

- [ ] Support overflow-only commands when a menu identifies its own target. The current native commands require named controls scoped to a visible item or header. Use Spotify for radio, credits, reporting, recent removal and playlist selection.
- [ ] Add folder moves, playlist and Blend creation, role menus and invitation review when Spotify provides unambiguous targets. Create currently opens Spotify's Library. Choosing Playlist there can create a list immediately.
- [ ] Support removing several playlist occurrences, duplicate selection and drag ordering once individual occurrences and the full list can be proved. Do not infer a duplicate from a track ID alone.
- [ ] Add owned playlist description and photo editing, move, deletion and non-owner copy. Verify the confirmation dialog belongs to the correct playlist. Check the proposed 90-day recovery period.
- [ ] For offline reading across restarts, require an encrypted owner cache and fresh proof. Current list and cover copies end with the session. Never download songs. Confirm custom order, site recency and any four-pin limit separately.

### Artists, spoken audio and playback

- [ ] Add advance saves. Confirm the difference between hiding an artist and excluding an item from taste.
- [ ] Handle episodes where Spotify offers a transcript only in a separate tab. The applet currently needs visible timestamped links for that episode.
- [ ] Support longer chapter lists, books with buttons instead of links and author pages without a separate Audiobooks section. Confirm the book and chapter before offering a destination.
- [ ] Add Android media controls when the applet can tie local output to the current item. The SDK exposes mute control and the [phone check](docs/verification.md#android-webview-signed-in) found no media element in the top document. Retire controls on transfer, ads, backgrounding, profile changes or loss of proof.
- [ ] Add native lyrics, limits and song background. Check the monthly lyrics allowance. Resume currently requires the visible player because a paused clock can belong to a transferred item.
- [ ] Resolve Connect or Cast identity, volume, transfer and timeout handling. A local clock alone cannot authorize a remote command. Retain explicit pause and mute recovery.
- [ ] Add actionable failure states for missing playlists, ads and denied playback. Distinguish missing markup from offline or empty responses.

### Profile and preferences

- [ ] Add native profile preview, photo editing, monthly top items, blocking and unblocking where Spotify proves the target. Account and privacy settings currently use the website.
- [ ] Map supported language, autoplay, silence skipping, crossfade, animation, quality, normalization, volume and notification controls. Verify explicit content, artist visibility, listening visibility, default playlist privacy and blocked people separately.
- [ ] Identify supported equalizer presets, six bands and reset. Check layout, play count, lyric screen wake, motion, lock screen and update controls.

## Verification still needed

- [ ] Repeat the same startup, first-content and scrolling journey on an authorized device. No matched before and after measurement is available.
- [ ] Check guest entry, the login handoff, rotation during startup and recovery on a phone. Check welcome layout, large text and font fallback in both themes.
- [ ] Check theme and text size after restart and profile switching. Verify settings from a failed startup and switch browsers with a compatible installation. Check WebView protected playback separately.
- [ ] Check live Home shelves, manual account recovery, Create handoffs and first search after a slow response. A guest Jazz search timed out on an earlier emulator build. The latest Samsung handoff preserved the query and filter. Diagnose the initial native timeout independently.
- [ ] Check every search category, suggestions, removals and Back. Verify duplicate row identity, episode sorting, creator and ownership filters, all layouts and Undo.
- [ ] Disconnect while reading a verified list, then reconnect and change accounts. Verify that the old list stays hidden after proof loss. Check nested folder navigation, collaborator controls and stopping a group of changes partway through.
- [ ] Check mobile widget proof, the private session switch, delayed results across owner changes, loaded profile and concert pages, date and venue combinations, queue sections and playlist metadata.
- [ ] Check which profile and playlist dialogs identify their target and expose the owner at the same time. Check draft review, invalid names and additional privacy prompts. Leave unverified forms in Spotify.
- [ ] With controlled data, verify both directions of offered commands. Interrupt after dispatch, restart, switch accounts and restore the original account. Check rejected edits and review of uncertain receipts without replay.
- [ ] Test actual local seek, episode speed, shuffle, repeat and timer cancellation. Check the current item on automatic advance and the website handoff after a transfer.
- [ ] Verify cache bytes before and after clearing. Check in-flight cover cancellation and cancellation of the Android share chooser.

## Follow-up work

- [x] ✅ Confirm Compose, the root spotify.com manifest and the first album journey in the [applet overview](README.md).
- [x] ✅ Verify visible sign-in, protected media consent and advancing song and podcast timers on the approved Android phone. See [mobile observations](docs/verification.md#android-webview-signed-in).
- [ ] Verify sound and distinguish a local player from a Connect mirror. Exercise native controls only with a confirmed local clock. Check interruption, background, headset and lock screen behavior separately.
- [ ] Repeat the five-track mobile album check with a long album and duplicate tracks. Filter focus stayed dismissed after a player visit on 869fb98.
- [ ] Repeat profile switching after sign-in, process death, rotation and switching during an interrupted page load. Prove owner identity before exposing personal library data.
- [ ] The [second search browser](docs/verification.md#search-after-a-player-visit) showed Playback disabled. Check whether a player visit with no audio and one during playback both allow the no-reload route. Verify scroll restoration, rapid edits, an interrupted load and renderer recovery. The first query, opening an album and returning to results passed.
- [ ] Repeat both paths out of search with the player already running. Player should leave the item and document intact. Open album should warn before replacing the player. Cancel must leave the original playback untouched.
- [ ] Both chooser checks reached Cancel. Inspect the public URL preview for each without sending.
- [ ] Check the exact no-results message on a live page. A synthetic query produced approximate matches. Do not translate a timeout into an empty result.
- [ ] The [filtered-album baseline](docs/verification.md#filter-return-and-frame-baseline) was repeated on 0e31c89. Check first launch and reconnect for blank frames.
- [ ] Investigate the higher frame counts on 0e31c89. Repeat the split measurements after isolating sheet animation and browser drawing. See the [second frame run](docs/verification.md#album-covers-and-player-visits-on-android-11).
- [ ] Matching results and rejection of a changed category passed on 89a446a. A changed term in Albums was rejected on 6d83956. Check editing during the return read and cancelling before timeout.
- [ ] Scroll quickly through album covers and interrupt a download. Check that cancellation releases a slot, one delayed retry handles transient failure and switching profiles discards the cache. DNS resolution can outlast the socket deadline.
- [ ] Check mobile artist identity and release headings in both an initial and a delayed render. Follow a linked album and verify Back restores the selected artist and original filter. Only six nested album returns are kept.
- [ ] Exercise rapid player searches with late rows. A node first observed after the route changed could pass the old-row check. It inspects up to 30 titled rows.

### Additional device checks

- [ ] Verify Songs against the newer track markup after be33fc2. Distinguish missing list identity from a verified empty list. Check episode titles against the selected show.
- [ ] Compare signed-out, Free and Premium behavior where available. Check consent dismissal and recovery, mute and explicit resume without replacing a playing document silently.
- [ ] Check 30 seconds of local playback and two transitions during ten minutes of navigation. Compare pause and seek with the active output device and verify that a Connect mirror cannot receive local controls.
- [ ] Verify one visible account widget before reading library links. Check a profile change during a pending action and duplicate playlist entries after a reload with controlled data.
- [ ] Check artist, show and episode fields on current Spotify layouts.
- [ ] Check which live podcast episodes expose timestamped transcript links. Verify search and the fallback to Spotify when only a transcript tab appears or no transcript is available.
- [ ] Check the first and last chapter and transcript links against the actual playback time in Spotify. Confirm that cancelling leaves playback untouched. After opening a link and returning, check the current episode, position and playing state.
- [ ] Follow an author to a book and back on Spotify. Check the filter and scroll position on return. Compare available samples and locked chapters without making purchases.
- [ ] Verify that Spotify retains an unfinished chapter and completion after reopening. Check the Library view after a profile switch, a disconnect and loss of account proof. The applet reads Spotify's progress and saves no local position.
- [ ] Recheck episode resume and incoming links.

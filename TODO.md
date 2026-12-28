# Spotify tasks

Use the matching sections of the [product specification](SPEC.md) for scope. An unmarked task can still need assessment.

## Applet settings

- [ ] ⚠️ Check the signed-out Moksha Settings gear during startup and recovery. Verify the active browser and debug state. Check GeckoView with a matching installation and return to WebView for protected playback.
- [ ] ⚠️ Change Appearance between the default Moksha theme and Classic dark. Check text size and theme after reopening and switching profiles.

## 1. Entry and consent

- [ ] Sign in for the first time.
- [ ] Allow protected audio.
- [ ] ⚠️ Check signed-out Home shelves and public search. Home requires a visible login button and no account widget.
- [ ] Sign in again after the session ends.
- [ ] Start and end a private session.
- [ ] Check or change the plan.
- [ ] Log out.

## 2. Home and recent activity

- [ ] ⚠️ Check the Music, Podcasts and Audiobooks filters against loaded Home shelves. Check shows without a heading separately.
- [ ] Open and play a personal mix.
- [ ] Look back at what you played.
- [ ] See what's new.
- [ ] See what friends play.
- [ ] Find and follow people.

## 3. Item menus and recommendations

- [ ] Save a song to Liked Songs.
- [ ] Remove a song from Liked Songs.
- [ ] Add a song to a playlist.
- [ ] Add to the queue.
- [ ] Keep a song out of your taste profile.
- [ ] Start a radio.
- [ ] Go to a song's artist or album.
- [ ] Read the credits.
- [ ] ⚠️ Check the Android chooser for a public song, album, artist, show and episode. Verify only the canonical link is offered and cancel.
- [ ] Deal with a song that isn't available.

## 4. Browse, search and events

- [ ] Browse a genre or mood.
- [ ] ⚠️ Check All results against linked tracks, albums, artists, shows, episodes, playlists, books, genres and profiles. Verify the current term and reject old rows.
- [ ] ⚠️ Check session suggestions, Remove and Clear all. A site visit or backgrounding discards recent terms.
- [ ] Find a concert and tickets.
- [ ] Use another site's page.

## 5. Personal library

- [ ] ⚠️ Verify filters, list and grid sizes, title, creator, date and duration order on a verified collection. Check site recency and custom order separately.
- [ ] ⚠️ Check name and creator search against the loaded collection. Verify that switching accounts clears filters.
- [ ] ⚠️ Check session pins and Undo. Spotify pins and their limits still need site verification.
- [ ] Save or remove an album, playlist, show or book.
- [ ] Make a folder.
- [ ] Organize folders.
- [ ] ⚠️ Check the Create handoff to Your Library. Spotify owns creation and naming. Verify creation once with a controlled account.
- [ ] ⚠️ Check Blend availability through Create in Spotify. Leave invitations unsent.
- [ ] Play and filter Liked Songs.
- [ ] Act on all Liked Songs.
- [ ] Start a new library.
- [ ] Keep a list readable offline.

## 6. Playlist ownership

- [ ] Play a playlist.
- [ ] Add songs from inside a playlist.
- [ ] Remove one song.
- [ ] Reorder songs or remove several.
- [ ] Sort or search inside a playlist.
- [ ] Edit the name, description or cover.
- [ ] Make a playlist public.
- [ ] Invite others to edit.
- [ ] Manage people in a shared playlist.
- [ ] Delete a playlist.
- [ ] Leave a playlist out of your taste profile.
- [ ] Save, copy or report someone else's playlist.

## 7. Artists and albums

- [ ] Follow or unfollow an artist.
- [ ] Explore an artist.
- [ ] Browse a discography.
- [ ] Stop hearing an artist.
- [ ] Report an artist.
- [ ] Play an album.
- [ ] Save an album for release day.

## 8. Spoken audio

- [ ] Find a podcast.
- [ ] Follow a show and get told about episodes.
- [ ] ⚠️ Check title search, reverse order and name order on the confirmed episode list.
- [ ] Rate a show.
- [ ] Learn about a show, hide it or report it.
- [ ] Play or continue an episode.
- [ ] Save an episode for later.
- [ ] Mark an episode as played.
- [ ] Find and listen to an audiobook.
- [ ] Finish a book or look up its author.

## 9. Player and devices

- [ ] Play and control music.
- [ ] ⚠️ Check seek against a local clock and one matching timeline. Reject volume sliders and transferred playback.
- [ ] Shuffle or repeat.
- [ ] Follow the lyrics.
- [ ] Learn about the current song.
- [ ] Recover a song that won't play.
- [ ] See and change the queue.
- [ ] Clear the queue.
- [ ] Play on another device.
- [ ] Control a podcast or audiobook.
- [ ] Change the speed.
- [ ] ⚠️ Check the episode timer, cancellation, local pause on expiry and background handling.

## 10. Profiles and settings

- [ ] Edit your profile.
- [ ] See your top artists and songs.
- [ ] Follow or unfollow someone.
- [ ] Block, unblock or report someone.
- [ ] ⚠️ Search device and Spotify settings. Verify account-specific controls in the visible browser.
- [ ] Tune the sound.
- [ ] Choose what others see.
- [ ] Free up space.

## Interaction details

- [ ] ⚠️ Check one verified Spotify owner per active browser profile. Reject missing proof and discard private rows on account changes.
- [ ] Let people hold items or use the menu to start artist radio, queue a release, add it to a playlist, remove a recent item or share.
- [ ] Show the shared song and taste match for a daily Blend.
- [ ] Keep the current row visible in album and playlist views.
- [ ] ⚠️ Check enlarged covers, artist, title and duration sorting on albums. Verify dates in collections and add album order when Spotify exposes that column.
- [ ] Confirm wider changes such as making a playlist public, deleting folders, removing duplicates, clearing the queue or signing out.
- [ ] Offer Undo on reversible edits.

## Preferences and storage

- [ ] Set language, autoplay, crossfade and duration, podcast silence skipping, moving covers and interruption behavior.
- [ ] Set listening visibility, recent artists, default playlist privacy, blocked people, explicit content, hidden artists and taste exclusions.
- [ ] Choose quality by network, normalization and volume level.
- [ ] Provide local equalizer presets, six adjustable bands and reset only where supported.
- [ ] Configure compact layout, play counts, screen wake during lyrics, motion and text size.
- [ ] Manage artist, podcast, playlist and concert notifications and lock-screen controls.
- [ ] Show storage used by lists and covers.
- [ ] ⚠️ Verify the cover cache size, clear confirmation and resulting bytes. Check that in-flight reads do not repopulate the cleared cache.

## Recovery and decisions

- [ ] Distinguish loading and failed Home, Library, album and search views, offline results, ticket failures, session expiry and incompatible site changes.
- [ ] Explain denied or unsupported protected audio, unavailable tracks, player startup failures, remote timeouts, lyrics limits and missing playlists.
- [ ] Confirm signed-in menus and consequential actions with controlled data.
- [ ] Verify the proposed four pins, seven-day invitations, 90-day playlist recovery, six-hour private sessions and monthly lyrics allowance.
- [ ] Reconcile equalizer state, timer cancellation, taste exclusions versus hidden artists, event date versus place, empty likes guidance, edit selection and errors, storage return and mini-player persistence.
- [ ] Define signed-out Library and Create, routes to followers and alert consent, removal of likes, follow prompts and unpinning across item types.

## Follow-up work

- [x] ✅ Confirm Compose, the root spotify.com manifest and the first album journey in the [applet overview](README.md).
- [x] ✅ Verify visible sign-in, protected media consent and advancing song and podcast timers on the approved Android phone. See [mobile observations](docs/verification.md#android-webview-signed-in).
- [ ] Verify sound and distinguish a local player from a Connect mirror. Exercise native controls only with a confirmed local clock. Check interruption, background, headset and lock screen behavior separately.
- [ ] Repeat the five-track mobile album check with a long album and duplicate tracks. Filter focus stayed dismissed after a player visit on 869fb98.
- [ ] Repeat profile switching after sign-in, process death, rotation and switching during an interrupted page load. Prove owner identity before exposing personal library data.
- [ ] The [second search browser](docs/verification.md#search-after-a-player-visit) showed Playback disabled. Check whether a player visit with no audio and one during playback both allow the no-reload route. Verify scroll restoration, rapid edits, an interrupted load and renderer recovery. The first query, opening an album and returning to results passed.
- [ ] Repeat both paths out of search with the player already running. Player should leave the item and document intact. Open album should warn before replacing the player. Cancel must leave the original playback untouched.
- [ ] Both chooser checks reached Cancel. Inspect the public URL preview for each without sending.
- [ ] Identify a reliable empty search marker. A synthetic query produced approximate matches. Do not translate a timeout into an empty result.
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
- [ ] Recheck episode resume, chapter and transcript boundaries, locked books and incoming links without making purchases.

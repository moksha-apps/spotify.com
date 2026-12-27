# Spotify product specification

People browse Home, Search and Library or use Create while the current item stays above navigation. Spotify's web player supplies playback. The target describes one Spotify account. Resolve how that scope fits existing isolated profiles before changing account behavior.

These are target behaviors. Verify site permissions, account eligibility and device support before offering an action. The [task list](TODO.md) tracks delivery and open decisions.

## 1. Entry and consent

Allow signed-out exploration. Use Spotify's own pages for authentication, password, plan and payment. Explain setup progress through account, library and player readiness. Ask separately for protected playback and keep browsing available after refusal. Support reconnection, logout and a clearly labeled private session that can end early.

## 2. Home and recent activity

Show six frequent destinations above the site's ordered shelves. Scroll across or open an entire shelf. Filter to music, podcasts or audiobooks. Open personal mixes, recent plays, new releases, new episodes, artist suggestions and listening activity. Find friends and follow people subject to privacy.

## 3. Item menus and recommendations

Use a long press or overflow menu consistently. Let listeners like or unlike, add to a playlist or queue, exclude an item from taste calculations, start radio, navigate to artists and releases, inspect credits and share. Mark explicit or unavailable music and explain restrictions. Offer Undo for reversible changes.

## 4. Browse, search and events

Browse categories, moods and genre collections. Show recent terms, removable history and live suggestions. Filter results across songs, artists, playlists, albums, shows, episodes, books, profiles and genres. Filter concerts by date and place. Show venue and time before opening an outside ticket seller with a clear return.

## 5. Personal library

Search and filter by type, creator or ownership. Allow clearing the selected filter, sorting by recent use, date added, name, creator or custom order, and switching between compact, regular and two grid sizes. Pin items, save or remove releases, shows and books, and manage nested playlist folders.

Create playlists and Blends, invite a friend and browse Liked Songs with filters, playback and bulk actions. Put saved episodes within reach. Allow offline reading of lists and covers only. Never offer song-file downloads.

## 6. Playlist ownership

Show owner, cover, visibility, track count, duration and current track. Allow play, shuffle, queue, search, manual order and sorting by track metadata. Add songs, handle duplicates, remove individually or in bulk and drag to reorder. Let owners edit metadata and artwork, change visibility, manage invitations and contributors, share, move, exclude from taste and delete. Support saving, copying and reporting another person's playlist. Revert refused edits with an explanation.

## 7. Artists and albums

Offer popular tracks, discography, appearances, similar artists, biography and radio. Follow, hide, share or report an artist. Show album details, enlarged cover, track order and current playback. Allow saving, playback, sharing and advance saves for upcoming releases.

## 8. Spoken audio

Browse podcast collections and shows with descriptions, ratings, following, episode alerts, filtering, sorting, search, hiding and reporting. Resume episodes, mark them played and save to Your Episodes. Provide transcripts and chapter navigation when available. Browse books by author, sample locked titles, use Spotify for purchases and retain chapter progress through completion.

## 9. Player and devices

Expand the mini player into artwork, seek, playback, shuffle, repeat, save, lyrics, song background and Android media controls. Separate now playing, manually added items and source continuation. Support queue reordering, removal and clearing. Identify the active Connect or Cast device, adjust volume and handle transfer failure without claiming local audio.

Use 15-second skips, speed and a cancellable sleep timer for spoken audio. Show chapters, episode transcripts where available and book authors. Keep playing state accurate through ads, interruptions and remote playback.

## 10. Profiles and settings

Let people edit their public identity, preview its public appearance, inspect monthly top artists and tracks, public playlists and social connections. Support following, blocking and unblocking. Send reports to Spotify. Make preferences searchable and distinguish account changes from device settings. Offer version, updates and original-page access.

## Interaction details

Resolve the single-account product scope against existing browser profiles without exposing another listener's library.

Let people hold items or use the menu to start artist radio, queue a release, add it to a playlist, remove a recent item or share. Show the shared song and taste match for a daily Blend.

Keep the current row visible in album and playlist views. Support enlarged artwork, search within collections and artist, album, title, date or duration ordering where applicable.

Confirm wider changes such as making a playlist public, deleting folders, removing duplicates, clearing the queue or signing out. Offer Undo on reversible edits.

## Preferences and storage

Set language, autoplay, crossfade and duration, podcast silence skipping, moving covers and interruption behavior.

Set listening visibility, recent artists, default playlist privacy, blocked people, explicit content, hidden artists and taste exclusions.

Choose quality by network, normalization and volume level. Provide local equalizer presets, six adjustable bands and reset only where supported.

Configure compact layout, play counts, screen wake during lyrics, motion and text size. Manage artist, podcast, playlist and concert notifications and lock-screen controls.

Show storage used by lists and covers. Confirm clearing and report the resulting space.

## Recovery and decisions

Distinguish loading and failed Home, Library, album and search views, offline results, ticket failures, session expiry and incompatible site changes.

Explain denied or unsupported protected audio, unavailable tracks, player startup failures, remote timeouts, lyrics limits and missing playlists. Confirm signed-in menus and consequential actions with controlled data.

Verify the proposed four pins, seven-day invitations, 90-day playlist recovery, six-hour private sessions and monthly lyrics allowance.

Reconcile equalizer state, timer cancellation, taste exclusions versus hidden artists, event date versus place, empty likes guidance, edit selection and errors, storage return and mini-player persistence.

Define signed-out Library and Create, routes to followers and alert consent, removal of likes, follow prompts and unpinning across item types.

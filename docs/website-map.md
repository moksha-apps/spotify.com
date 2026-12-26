# Spotify web player field notes

Problem ID: spotify-android
Problem: Build a Spotify Android client on Moksha
Spirit animal: 🐋 Whale

## Observation boundary

These are observations from a signed-in desktop web player. Repeat them on Android before relying on selectors, playback rights or layout. The tab disappeared twice during Home filter changes. Reopening the player restored the signed-in session. No account changes were needed. A control's presence says nothing about entitlement or success.

## Navigation and data

* Home showed All, Music, Podcasts and Audiobooks above shortcuts and horizontal shelves. Section links, albums, playlists, artists, shows, episodes, collections and Recents coexist. A card can have a preview, play, overflow and save action alongside the destination. Keep navigation separate from play. Do not infer the item kind from a square image. Repeated links and controls appear in the document outside the main results.
* Browse opens Search. Browse all linked to genres, concerts and podcast charts. A query entered through the search combobox and Enter produced All, Playlists, Songs, Artists, Albums, Profiles, Podcasts & Shows, Audiobooks, Genres & Moods and Authors. Setting the input value and dispatching input alone left Browse all visible. Wait for a matching results route and results or an explicit no-results message. Ignore replies for older queries.
* On an album, the artwork opens separately. The header included Play, Explore, Shuffle, Save, Download, overflow and List. Track rows linked to tracks and artists. The header row included number, title and column selection. Exclude header rows. One track menu offered Add to playlist, Add to Liked Songs, taste exclusion, radio, artist, credits, Share and desktop handoff. Queue was absent there. Resolve the current row again before acting. A track may occur twice.
* The artist URL changed before any artist rows rendered. A populated example had verification, Follow, Popular with five rows and See more, then Discography filtered by popular releases, albums, singles and EPs or compilations. Featuring, About, Discovered on, Fans also like and Appears On were separate sections.
* A playlist linked to its owner. It added Album and Date added columns. Its menu offered library save, taste exclusion, Add to folder, Share and desktop handoff. This was another owner's list. Never assume edit rights. A public profile showed Follow, Public Playlists, Recently played artists, Followers and Following.
* Your Library has collapse and expand controls, its own search and a combined recency and layout selector. Liked Songs has a separate Play target. Create offered Playlist for songs or episodes, Blend for friends and Folder for grouping. Selecting a direct collection anchor did not open Liked Songs in this layout. Inspect the live library row before choosing a target.
* A show exposed artwork, Follow, ratings, About, All Episodes and recommendations. Episode rows offered save to Your Episodes, Download and Copy link. Episode detail linked back to its show. Description expanded inline. Transcript and Chapters were separate tabs. Similar episodes followed. Treat those tabs as optional per episode.
* What's New opened the content feed. Listening activity was separate. The account menu exposed Account, Profile, Recents, upgrade, support, download, Settings, logout and an updates item. Settings included search, account edit, language, streaming quality, normalization, compact library, now-playing panel, shortcut hints, Canvas, other video and an equalizer with six bands. Keep account management on the site.

## Transport and remaining observations

The player exposed shuffle, previous, pause, next, repeat, queue, Connect, mute and full screen. A pause label appeared even with a zero-length timeline and an empty queue offering Find something to play. Require item identity and playback progress before claiming success. The volume range ran from zero to one. Another range resized the library. Never select by range index. Connect reported no other devices. Keep local and remote state distinct.

Still to trace with suitable access: signed-out and restricted playback, ads, timed lyrics, queue edits and history, device transfer, chapter seeking, audiobook previews and locked chapters, saved albums, library filters, notification detail, account switching, and owned playlist creation, editing, folders and collaborator permissions. Use synthetic playlists only. Stop before sending invitations or making purchases. No background, hardware or playback behavior follows from these desktop observations.

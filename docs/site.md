# Spotify web player field notes

Problem ID: spotify-android
Problem: Build a Spotify Android client on Moksha
Spirit animal: 🐋 Whale

## How the current reader uses Spotify

These observations describe specific layouts. Spotify can show controls that the applet cannot identify or operate. The [product spec](../SPEC.md) describes what a person can do now. The [work list](../TODO.md) records missing evidence.

### Account and list ownership

The [account reader](../account.ts) can open the wide layout's account menu behind the applet. It looks for one visible menu with a logout marker and a single visible Profile link on the Spotify origin. It checks the original account button, label and document again. The label alone cannot establish identity.

The phone layout can instead expose Home, the settings button and a menu. The reader looks for Profile and Log out together in the same menu it opened, follows Profile and checks the resulting user route. It tries to undo only its own navigation. **Log out does not identify the account.** Neither a public profile, a playlist creator nor the absence of a login button is sufficient. A page with no conflicting signal can still lack a named owner.

The [session code](../src/main/java/applet/Site.kt) tracks both pages, rechecks ownership and hides private lists on disagreement. A sign-in offer can appear briefly while Spotify loads. A short notice in place of the page can mean a load failure. Neither establishes who is signed in.

### Search evidence

On an observed category change, Spotify kept ten category links, moved the selected chip and changed the address. On an earlier build a first search succeeded while later searches with other words timed out. Reuse of result elements is one possible explanation. The phone check did not establish that cause.

The [search reader](../search.ts) compares the address, visible input and category evidence. During a change it remembers earlier elements and destinations. Hiding one old link cannot release an unchanged neighbor. Legitimate overlap can be withheld, and replacing every element can admit stale content. An unchanged empty heading can also leave a search unread. See [the current phone run](verification.md#current-dev-build) for the narrower result actually observed.

### Empty lists and changes

The [collection reader](../collection.ts) distinguishes a playlist's own track list from recommendations. It checks the playlist identity and empty-list suggestions. Your Episodes has a separate podcast discovery link. Liked Songs has no verified empty signal. A transient zero can belong to a previous page. The applet does not infer an empty collection from that number.

The [page action reader](../actions.ts) and [Android action handler](../src/main/java/applet/Actions.kt) permit no Spotify writes. The website can display a playlist title without a unique destination or a save notice without naming the item. Observing a control, delivering a press and attributing a result to that exact occurrence are separate checks. A listener on one document cannot protect a replacement document.

### Idle output on the phone

On the earlier idle Home check at `44ece64`, the narrow page had no main region, rows, labelled Play or visible media element. The wide page showed a disabled volume input and a disabled Pause button. Connect to a device was enabled. Card play controls were hidden until hover. This check covered neither an open album nor a playlist or track page. A neutral Connect button gives no assurance of local output. A named output or picker can still escape the current scan inside main content.

## Earlier website observations

The following sections record desktop and mobile layouts from earlier investigations. Instructions about reading the site describe the layout under observation. They do not enable transport, account changes or older navigation in this build.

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

The first desktop check left restricted playback, ads, timed lyrics, queue edits, transfers, chapter seeking, book access, notifications and collaborator permissions unverified. Use synthetic playlists only. Stop before sending invitations or making purchases. No background, hardware or playback behavior follows from these desktop observations.

## Library and history follow-up

Opening the Liked Songs collection directly worked. Its grid had Title, Album, Date added and a column selector, plus Shuffle, Download and List. The account menu's Recents destination initially showed only a heading. Once loaded, it grouped listening events by context and song count. Expanding a group added three rows in one example and changed Expand to Collapse. Preserve group identity and expansion state. Treat this as separate from Quick Access and the pending queue.

## Owned playlists and books

Create then Playlist immediately created an empty list with an automatic name. The empty page exposed Choose photo, Name & details, Add and a song or episode search limited to 80 characters. Editing exposed a name field, optional description, photo actions and a privacy toggle. Choosing private changed the toggle to Make public. Save opened a second confirmation with Cancel and Make private. Only after that confirmation did the header and menu reflect the new name and private state. Re-read both before reporting success. Do not replay Create on timeout.

The private owner's menu included Edit details, Delete, Make public, Invite collaborators, taste exclusion, Move to folder, Share and desktop handoff. Move to folder opened a second menu with Create folder. No invitation sent, no folders created and no deletion attempted. The separate duplicate-entry check below covers only the observed desktop list.

Browse then Audiobooks led to a genre hub with releases, editorial playlists, author links and recommendations. A book used the same show route as a podcast. Check cover and chapter controls before choosing the layout. The detail offered Save, Download, description expansion, a trailer button, ratings and recommendations. Main and chapter controls reported unavailable independently of the trailer. Load more chapters increased the number of play controls from seven to thirteen. A chapter is not playable merely because it has a button. An author page showed Follow, Audiobooks, About and per-book save, download and link controls.

## Album field check

A second album confirmed the desktop album page marker and entity header. Use the header's h1 and creator link. The track list included a grid header at row index one. Read the visible number cell when numeric. A grid position can include disc separators. One track listed four artist links. Read its internal track link separately, then its artist links and final time cell. Preserve repeated recordings as separate rows. Verify a separate layout before applying this rule to phones.

The first Compose reader showed up to 50 mounted tracks after leaving a visible album. It omitted duration when the final cell contained something other than a timestamp. This check could not establish completeness for a virtualized album.

## Editing duplicate playlist entries on desktop

In an empty private test playlist, entering a track and artist in Search for songs or episodes produced a separate grid of suggestions. Add inserted the track immediately. The second Add on the same result inserted another copy without a duplicate confirmation. Both entries linked to the same track. The playlist count went from zero to one to two. The menu on the second entry offered Remove from this playlist. Removing it left one entry. Removing the remaining test entry restored the initial empty list.

Scope actions to the intended grid before resolving an occurrence. The playlist used playlist-tracklist, the inline search used playlist-inline-curation-loaded-results and the recommendations used track-list. Row numbers and Add buttons repeated between grids. An identifier for the recording cannot distinguish two entries in the playlist. Read the current list before the action and reconcile count and order afterwards. Do not retry an uncertain Add.

## Updates, listening activity and library layout

What's New navigated to content-feed. The Music and Podcast & Shows filters were checkboxes, both initially unchecked. The feed exposed play, save and overflow controls. Listening activity opened a separate panel while the content feed remained in place. The toolbar button reported expanded state. This account saw an explanation of friends' listening activity and settings. No sharing preference changed.

Expanding Your Library replaced the compact grid with a treegrid. The observed choices were Playlists, Artists and Podcasts. Derive filter availability from the current account. The expanded menu offered Recents, Recently Added, Alphabetical and Creator. Its four layouts were Compact list, Default list, Compact grid and Default grid. The accessible name combined the current sort and layout. Escape closed the menu. Minimize returned the panel to its original width.

## Desktop queue state

The control-button-queue button used aria-pressed to expose whether the panel was open. The observed transition from false to true showed Find something to play. This confirms an empty panel in that desktop session. It does not establish whether the phone queue was empty or which actions a populated queue supports.

## Show and episode identity

In the signed-in desktop web player, a public show search linked to a /show/ address. The show heading was followed by About and All Episodes. Six episode title links were visible under [data-testid="show-all-episode-list"]. The structure was a tree grid, an infinite scroll list, a row, an episode wrapper, a group and an h3 with a title anchor. The canonical link was absent. A direct load supplied the address. The show route is shared with books, so don't assume all shows have episodes.

On Samsung b42941e the show address and heading matched but the adapter reported links outside the verified list. Never use arbitrary episode links from elsewhere on a show page. Only accept individual title elements. Whole cards can include private listening progress. No website progress labels belong in the public result.

In the subsequent signed-in desktop Home check, user-widget-link was a visible button with an expansion state and label. It neither contained nor sat inside a profile anchor. Its label is not a stable owner identifier. The applet needs independent account proof before displaying private rows.

The direct mobile show on 2bf972f then reached a bounded list but could not confirm an episode title in the permitted markup. Use a desktop layout for reading titles only when the show address and heading were confirmed and the mobile list structure failed. Do not change the player, protected media options, owner proof or service entitlements to try a layout.

On 1159564 a direct track query reached the matching search input but no validated rows. Switching to Albums kept the words and populated releases, including the expected album. Matching by style alone would confuse songs and albums. An in-page return needs a song label, track-specific marker or matching direct track link in addition to the route, query and fresh row checks.

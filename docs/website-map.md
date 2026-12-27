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

## Library and history follow-up

Opening the Liked Songs collection directly worked. Its grid had Title, Album, Date added and a column selector, plus Shuffle, Download and List. The account menu's Recents destination initially showed only a heading. Once loaded, it grouped listening events by context and song count. Expanding a group added three rows in one example and changed Expand to Collapse. Preserve group identity and expansion state. Treat this as separate from Quick Access and the pending queue.

## Owned playlists and books

Create then Playlist immediately created an empty list with an automatic name. The empty page exposed Choose photo, Name & details, Add and a song or episode search limited to 80 characters. Editing exposed a name field, optional description, photo actions and a privacy toggle. Choosing private changed the toggle to Make public. Save opened a second confirmation with Cancel and Make private. Only after that confirmation did the header and menu reflect the new name and private state. Re-read both before reporting success. Do not replay Create on timeout.

The private owner's menu included Edit details, Delete, Make public, Invite collaborators, taste exclusion, Move to folder, Share and desktop handoff. Move to folder opened a second menu with Create folder. No invitation sent, no folders created and no deletion attempted. Playlist track edits remain unverified.

Browse then Audiobooks led to a genre hub with releases, editorial playlists, author links and recommendations. A book used the same show route as a podcast. Check cover and chapter controls before choosing the layout. The detail offered Save, Download, description expansion, a trailer button, ratings and recommendations. Main and chapter controls reported unavailable independently of the trailer. Load more chapters increased the number of play controls from seven to thirteen. A chapter is not playable merely because it has a button. An author page showed Follow, Audiobooks, About and per-book save, download and link controls.

## Album field check

A second album confirmed the desktop album page marker and entity header. Use the header's h1 and creator link. The track list included a grid header at row index one. Read the visible number cell when numeric. A grid position can include disc separators. One track listed four artist links. Read its internal track link separately, then its artist links and final time cell. Preserve repeated recordings as separate rows. Verify a separate layout before applying this rule to phones.

The first Compose reader shows up to 50 currently mounted tracks after leaving a visible album. It omits duration when the final cell contains something other than a timestamp. It cannot establish completeness for a virtualized album. An absent grid supplies no list. No automatic navigation or media request occurs.

## Android phone observations

On the default mobile layout, Home had an Open App link and a menu in the top right. Menu then Log in opened the Spotify account page. The page offered email, phone, Google, Facebook and Apple. Continue with Google led to the Google Accounts origin and returned to the player. A redirect alone does not establish account proof.

The first phone build showed Playback disabled after the return. The notice lists protected content, incompatible browsers and private browsing as possible explanations. It does not identify which cause applies. Keep the site accessible and report the notice. Do not present a successful sign-in or a playing item based on navigation alone.

To check the new opt-in, open the player, verify the permission prompt names the player origin, and check what happens after the decision. Test a cold start as well as a return from sign-in. If the site starts before the native screen reveals it, the browser should wait until the site is visible before asking. A platform grant does not confirm service entitlement or audio output.

## Android WebView, signed in

Tested the standalone Dev applet on Android 11. Sign-in used Google's visible flow. Before the protected-media change Spotify showed Playback disabled. After an in-place upgrade, the browser asked to share a protected media identifier with the Spotify player origin. Consent let the session proceed. A new player can ask again. A second local profile showed Log in while the original retained its library and listening position. This covers one signed-in and one signed-out profile.

Mobile search first opens Browse. Tap the search field again to enter text. The Albums filter changes the result list. On an album, find the parent of entity-bottom-section and its h1 and artist link. Its next sibling contains infinite-scroll-list. Only direct track-row groups belong to the album. Recommended releases follow separately. An internal track link can contain a long edition name. Several artist links can appear in one row. The five observed rows had no desktop number or duration cell. The native list showed all five. Filtering reduced the list to one result and then showed the empty message for a longer query.

The floating-now-playing-bar opens npv-container. Its header can link back to the source album. Do not use a global Play selector. The album, mini-player and expanded player can all remain mounted at once. Check disabled state on each npv button. Previous and Shuffle were disabled while Next and Repeat were enabled. Connect opened a separate view with a device list and volume slider. No transfer attempted. Android Back dismissed the website and kept the document alive. Returning from a focused native filter brought back the keyboard. The follow-up fix clears focus before the visit.

An episode advanced past one minute. While paused, the two skip buttons moved the position from 0:36 to 0:51 and back. The album play button selected a track other than the first one. Its time advanced beyond two minutes across visits to Compose. After a restart the website restored a paused position. These checks establish visible playback progress only. No independent sound, lock screen or headset check. The observed page exposed no audio or video element in the top document. The native transport requires one matching local clock and English Play or Pause labels. Until that evidence is available, use the website controls. A visible timer alone can represent another device.

## Album search on Android

The Albums chip led to /search/album/{query} on this phone. Search-page contained an input with the current term and an infinite-scroll-list with 20 direct groups in the sample. The groups had no anchor to the album. The title paragraph ID used listrow-title- followed by the 22-character album ID. The first ID matched the album opened from the result. Read the subtitle next to the title wrapper. Do not use the first album link anywhere on the page. Language links elsewhere contained the same path segment.

An intentionally unusual term still produced albums. Spotify can return approximate matches. Treat missing rows as unconfirmed until an explicit empty state is observed. The native reader checks the term against the input and the route. It limits a snapshot to 30 results. Search and detail reads use a separate browser context. Returning to the current player keeps its document. Opening a selected album in that player asks before replacing the document. Check each behavior on a phone before relying on it.

## Editing duplicate playlist entries on desktop

In an empty private test playlist, entering a track and artist in Search for songs or episodes produced a separate grid of suggestions. Add inserted the track immediately. The second Add on the same result inserted another copy without a duplicate confirmation. Both entries linked to the same track. The playlist count went from zero to one to two. The menu on the second entry offered Remove from this playlist. Removing it left one entry. Removing the remaining test entry restored the initial empty list.

Scope actions to the intended grid before resolving an occurrence. The playlist used playlist-tracklist, the inline search used playlist-inline-curation-loaded-results and the recommendations used track-list. Row numbers and Add buttons repeated between grids. An identifier for the recording cannot distinguish two entries in the playlist. Read the current list before the action and reconcile count and order afterwards. Do not retry an uncertain Add.

## First Android search run

On db45911 a native album query returned multiple editions. The first result opened the expected five tracks. Cancel preserved the detail screen and Back restored the query and results. A second visit timed out and Retry restored the album. Confirming Open album reached the correct Spotify page. Play stayed idle when that navigation replaced the first player visit before consent.

On a cold start with the player opened first, the permission prompt appeared. After consent the existing item resumed. Search timed out during playback. The timer advanced from 2:41 to 4:31 during native browsing. The expanded player changed tracks automatically after 5:08 and the next timer advanced from 0:01 to 0:13 before pause. Sound, remote takeover and uninterrupted background output remain unconfirmed.

The next upgrade to 869fb98 opened the expected release on first search. Album Share opened the system chooser and Back dismissed it without sending. The first visit exposed the protected-media prompt. After consent the paused position returned. The album reopened while the music timer advanced. Repeating the same search still timed out before the result list appeared. Returning to the player showed the timer at 1:22, up from 0:13. It paused at 1:33. A subsequent change keeps confirmed results when the query has not changed. Test a different query as well.

## Updates, listening activity and library layout

What's New navigated to content-feed. The Music and Podcast & Shows filters were checkboxes, both initially unchecked. The feed exposed play, save and overflow controls. Listening activity opened a separate panel while the content feed remained in place. The toolbar button reported expanded state. This account saw an explanation of friends' listening activity and settings. No sharing preference changed.

Expanding Your Library replaced the compact grid with a treegrid. The observed choices were Playlists, Artists and Podcasts. Derive filter availability from the current account. The expanded menu offered Recents, Recently Added, Alphabetical and Creator. Its four layouts were Compact list, Default list, Compact grid and Default grid. The accessible name combined the current sort and layout. Escape closed the menu. Minimize returned the panel to its original width.

## Filter return and frame baseline

On the 869fb98 default Dev build, the album and track Share buttons each opened Android's chooser. Both checks stopped at Cancel. After the keyboard was dismissed, a filtered album retained one matching row through a player visit and Back. The keyboard stayed closed. Repeat search also timed out with playback paused.

On Android 11 the same filtered album, paused player and Back journey recorded 12 of 49, 10 of 51 and 27 of 52 janky frames. Each run used the change in Android's cumulative frame counters, with three seconds on each screen. The larger run mixed search, Android chooser, keyboard and website interactions and had 572 janky frames in 1,503. This was a debuggable build with no controlled compilation profile. These counters do not measure time to first live content or audio continuity. Repeat the isolated journey after the foreground drawing change before drawing a conclusion.

## Album covers and player visits on Android 11

On f7ba22d, repeating a confirmed query reused the current list. An edited term opened a seven-track album before the first player visit. Returning after an interrupted search also produced results. A changed query during playback timed out. The timer advanced from 1:33 to 2:29, then paused. Retrying while paused timed out as well. The timeout alone does not establish a playback conflict or an empty list.

After an in-place upgrade to 0e31c89, the first album result opened five tracks. The native cover loaded, enlarged on tap and closed on tap. Spotify asked again for the protected media identifier after the confirmed album navigation. Closing the website and backing out of results returned to the native album with its cover. Filtering by one word left one row. The keyboard stayed dismissed and the same row remained after each player visit.

Repeating the filtered-album checks with the same three-second waits gave 27 of 53, 28 of 51 and 26 of 52 janky frames. A fourth run gave 22 of 50. The first three runs totalled 81 of 156, compared with 49 of 152 on 869fb98. These builds also differ in artwork and search code. This result does not isolate the effect of the background change. The app-wide frame summary counted no slow bitmap uploads. Only two detailed frame samples were available after each diagnostic read, too few to attribute the delay.

Three further runs on 0e31c89 sampled each direction separately. Opening the paused player accounted for 59 janky frames out of 67 and 10 missed deadlines. Closing it accounted for 14 out of 87 and 9 missed deadlines. Keep these counters separate. Android counted many more frames as janky on entry while deadline misses differed by only one. The same build timed out on a changed query after leaving search, opening the player and returning to search. No empty state was confirmed.
## Desktop queue state

The control-button-queue button used aria-pressed to expose whether the panel was open. The observed transition from false to true showed Find something to play. This confirms an empty panel in that desktop session. It does not establish whether the phone queue was empty or which actions a populated queue supports.

## Track selection and search handoff on 38fd980

Selecting a track before the first player visit displayed the matching title, artist and Open Spotify player. After that visit the same row offered Open track. Cancel left the one matching filtered row in place. Confirming opened the matching title, artist, album and duration in the visible website. Play remained a separate action.

A changed album query reached the expected search route. The separate browse reader stayed at Loading the search page until timeout. This means it saw the route but could not identify the input inside the search page. Search in Spotify showed a warning. Cancel kept the failure screen. Confirming opened the visible player, which requested consent again and then showed the correct query, Albums and results. Back returned to the previous failure. Verify that a later build restores only the matching live rows when the website closes. A different query or destination must leave Retry available.

On the same build, switching to Profile 2 opened an empty native search field and no previous list. A public query loaded there. Switching back to Profile 1 and submitting the same query before opening the player also worked. Removing the final character and submitting again produced an updated list. After opening the player, allowing its request and returning without starting a song, restoring that character reached the expected route but timed out at Loading the search page. Editing during the fallback warning cleared the warning. This narrows the reproduction to a player visit with consent. It does not establish that permission handling caused the missing input.

## Search return on 89a446a

Opening the player before the first native search reproduced the timeout without starting playback. After confirming Search in Spotify, the visible Albums category showed matches. Back restored the native list with the same search term. In a second handoff with an edited query, selecting Songs in the website before Back left Retry available. The old album list stayed hidden after the four-second return window. This checks a changed category. Separately check a different term in the same category.

## Early handoff on 6d83956

Search in Spotify appeared alongside Loading the search page. Cancel stayed on the same query. The timeout had elapsed by the next observation. On Retry, confirming during loading reached the protected media prompt before the deadline. In Spotify, extending the term while keeping Albums selected changed the results. After closing the keyboard and website, the native field retained its original term. Retry remained available and no mismatched rows appeared after six seconds.

## Search after a player visit

On f903f7e, the first query returned album rows. After opening the player and allowing the protected media request, an edited query showed the Playback disabled notice in the separate search browser. The route had changed, but the expected search field was missing. This explains the timeout in that run. The notice alone cannot identify which browser or account condition caused it.

On 0aea2e7, Search without reloading opened the current player without a new permission prompt. Selecting Search, entering the same term and choosing Albums in Spotify produced a native list on Back. This path requires entering the term again. Reload player with search remains a separate confirmed action that can interrupt playback.

On 32c68d1, the applet used a lowercase query and the website used title case. The notice persisted through the four-second grace period. Search without reloading opened the current document. Selecting Songs, then Albums and immediately pressing Android Back restored the album list. The first result opened the expected five tracks and cover. No network throttling or sound check was used.

The return reader checks the route, input, row IDs and English release labels. It waits for stable rows and rejects DOM rows retained under a different route. Localized labels and recycled rows can still prevent confirmation. An unconfirmed list should offer Retry. Check an interrupted return read separately.

## Show and episode identity

In the signed-in desktop web player, a public show search linked to a /show/ address. The show heading was followed by About and All Episodes. Six episode title links were visible under [data-testid="show-all-episode-list"]. The structure was a tree grid, an infinite scroll list, a row, an episode wrapper, a group and an h3 with a title anchor. The canonical link was absent. A direct load supplied the address. The show route is shared with books, so don't assume all shows have episodes.

On Samsung b42941e the show address and heading matched but the adapter reported links outside the verified list. Never use arbitrary episode links from elsewhere on a show page. Only accept individual title elements. Whole cards can include private listening progress. No website progress labels belong in the public result.

In the subsequent signed-in desktop Home check, user-widget-link was a visible button with an expansion state and label. It neither contained nor sat inside a profile anchor. Its label is not a stable owner identifier. The private collection must remain unavailable unless the page supplies independent account proof.

The direct mobile show on 2bf972f then reached a bounded list but could not confirm an episode title in the permitted markup. Use a desktop layout for reading titles only when the show address and heading were confirmed and the mobile list structure failed. Do not change the player, protected media options, owner proof or service entitlements to try a layout.

On 1159564 a direct track query reached the matching search input but no validated rows. Switching to Albums kept the words and populated releases, including Kind of Blue. Matching by style alone would confuse songs and albums. An in-page return needs a song label, track-specific marker or matching direct track link in addition to the route, query and fresh row checks.

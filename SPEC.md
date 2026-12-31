# Spotify applet behavior

Use the applet to browse Spotify, find music and spoken audio, inspect lists and prepare changes. For example, search for an album, open it, filter the songs and use a row's menu to see the credited artists. Tapping the song itself asks to play it. **Playback is off in this build.** Spotify's own page handles sign-in and every change to Spotify data.

The applet draws Android screens from what Spotify makes available on two pages. One reads lists, search results and details behind the screens. The other can come forward for login, the original page or a manual task. They can load at different times and disagree about sign-in. Public browsing can work while a private list remains unavailable. See the [site notes](docs/site.md) for evidence and the [work list](TODO.md) for the full screen and flow inventory.

## Opening the applet

- On a fresh start, Welcome has a scrollable introduction, Moksha Settings and two choices at the bottom. Log in waits for Spotify to open. Look around first finishes the introduction and allows browsing. A returning profile normally skips Welcome unless its choice is still pending.
- Log in opens Spotify's visible page. Complete authentication there and close it. The applet checks again before accepting a login. Closing early can return to Welcome. An incomplete or inconclusive login offers another attempt or the original page. A browser startup failure offers Try again and browser settings.
- A profile number selects a separate local browser session. A valid saved selection opens directly. If the selection is missing or invalid, choose a readable profile even if only one remains. Adding one starts a separate session. Switching asks first and reopens the applet. A failed save reports the problem.
- If stored profile information exists but none is readable, retry or confirm setting up a new profile when available. The chooser withholds Add if it finds unreadable slots. The applet attempts to preserve unreadable records before starting over. This cannot recover a lost sign-in.
- Spotify must identify the current account before the applet shows private data. During a re-check it covers private rows, search history and drafts. Settings remains available. If the pages disagree, try again or open Spotify to resolve it. A timeout can show the unresolved message while a page is still loading. Expiry offers Log in. Losing the account clears its navigation, searches and prepared changes.

## Moving around

Home, Search and Library each keep up to 20 open pages. Switching tabs returns to the last page in that tab. Tap the selected tab again to return to its root. At the Home or Library root, reselecting requests the top of the list. Create opens a sheet over the current page. Settings, playlist editing and Add songs hide the bottom controls. Queue hides the tabs.

Scroll down a page or sideways through shelves and long rows of choices. A press dims the target and can shrink it slightly. Moving into a scroll cancels the press. Tap a card to open it, or hold it for its menu. Rows also offer More where shown. Artwork can expand from the selected card as the next page moves in. Tabs fade and shift with a sliding selection mark. Reduce motion uses fades in place of page movement.

Back closes the active question, sheet, enlarged cover, player or local search before leaving its page. Tap the dim area to cancel a question or dismiss a menu. Drag a sheet down by its handle or pull past the top of its contents. A short drag can settle back. On supported Android versions a Back gesture previews the return. Cancel it to stay. At a tab root Back returns to Home, then leaves the applet. Keyboard dismissal can consume Back first.

During a session, a page can retain its scroll, filter and order. After Android recreates the applet, it restores the selected tab and eligible addresses in that tab. Public details can reopen immediately. Private addresses wait for the same account and yield to newer navigation. Draft editors and artist shelves are omitted. A Home shelf can lose its title. Do not rely on exact position or unsaved text surviving recreation.

## Home, activity and discovery

Guest Home offers Log in. When there are no Home rows it shows Music, Podcasts, Audiobooks, New releases, Focus and Workout. Each tile submits a search. Podcasts chooses Podcasts & Shows. The others search All.

Member Home greets the listener by time of day. The bell opens What's new and the clock opens Recently played. Up to six Home or Quick access links precede horizontal shelves. Large text can collapse pairs to single rows. Music, Podcasts and Audiobooks appear as filters when more than one kind is available. Tap a filter again to remove it. Filtering returns to the top. A playlist can mix kinds.

Open a shelf heading to see its loaded cards in a grid. The shelf can change as Spotify refreshes. If it disappears, go back to Home. During a proof check the applet hides the shelf name. Recents offers filters for the available kinds. What's new offers Music and Podcasts & shows once it has rows. No rows leads to discovery or retry. The applet cannot infer a complete history, listening dates or friends' activity.

## Search and concerts

Browse all shows topics and a concerts shortcut. Tap the field for recent terms and recently opened results. Tap a term to repeat it or an item to open it. Remove entries individually or confirm Clear. The applet keeps up to ten distinct submitted terms and twelve opened destinations in memory. Opening Spotify, stopping the applet or losing the account clears this history. A submitted term can remain in the field through a site visit.

The field accepts up to 90 characters. Press the keyboard Search key to submit. Blank input and single or double dots do nothing. With no history, unsubmitted text can leave an empty area beneath the field. Only a confirmed guest with text in the field sees Suggest while I type. Turning it on asks first. Subsequent edits with at least three trimmed characters can request results after a 600 ms pause and a fresh guest check. This shows results without completing words. Signing in turns suggestions off.

Changing the words withdraws previous hits. Search shows placeholders while it waits. The result tabs scroll horizontally through All, Songs, Artists, Playlists, Albums, Podcasts & Shows, Episodes, Audiobooks, Profiles and Genres & moods. Changing category searches the submitted words again. All labels the first accepted hit Top result. It groups the remaining hits by kind and shows up to five distinct destinations per group, with See all where supported. Albums and Playlists use grids. Other filtered results use rows. Back out of the field to clear it and return to Browse all.

| State | What happens next |
| --- | --- |
| Confirmed no matches | The message repeats the query and suggests changing it. A filtered miss keeps the tabs. |
| Unreadable answer | The reader allows 15 seconds after setup. Search again retries. A second ordinary failure offers Search on Spotify. Repeating the same address can still time out. |
| Interrupted search | The words stay. Search again requires a deliberate press. A cancelled suggestion disappears. |
| Search on Spotify | A signed-in visitor usually types again on a blank search page unless the current page already matches. A confirmed guest can carry the query over. A changed request can cancel opening. |
| Return after failure | The applet looks for matching live results for up to seven seconds. A mismatch keeps the failure and can show available site filters. |
| Offline without hits | Search matches up to 20 distinct loaded titles or creators. A miss here says nothing about the full catalog. |

Open linked genres as lists. Concerts can narrow loaded listings by text, venue and date. Type a city or venue to match the displayed venue text. Choose a date from those loaded or reset to Any date. Use the event menu to open Spotify for details and ticket availability. There is no native ticket purchase or location lookup.

## Item menus, sharing and website visits

Tap a track or book chapter to request playback. Tap an episode row to read the episode. Its Play button makes a separate request. A marked unavailable item offers Close or Find another version, which searches Songs using the title and creator. Explicit labels depend on the page.

Hold an item or use More. The menu can show placeholders while Spotify supplies actions. It offers linked artists, show, profile or album when identified. Credits lists performers and offers the site for more. Log in to save appears for guests. A generic saved state does not identify the destination list. A missing option can mean the page supplied no usable control.

Share offers Copy link or Send with another app for supported public addresses. Android lets the person choose a recipient or cancel. Albums, tracks, artists, shows, episodes and playlists also offer Copy embed code. Profiles support links only. Copy and share failures show a message.

See it on Spotify brings the website forward. The applet first requests silence and can decline to open if it cannot confirm it. Replacing a previously visited document can prompt about losing unfinished work. If the destination or account changes, the applet can stop the visit or show a generic heading. Check the visible page before acting. Android can ask about protected media when the site opens. Closing the page returns to the applet for a fresh check. Outside links use a separate browser sheet where supported. If opening fails or the browser cannot show it, copy the address.

## Library and playlists

Guests can open public artist, album, show, episode and author details, genres and concert listings. Other lists, including individual playlists and profiles, offer login or the original site. Signed-out Library offers Log in or Look around first, which opens Search. A verified library adds Liked Songs and Your Episodes when missing from the unfiltered loaded list. Search within Library focuses a local field. It matches titles, creators and albums. A miss offers a full Spotify search. Clearing filters recovers hidden rows. A library with no readable rows offers a new playlist, podcasts or retry.

Filter by available kinds and narrow playlists to By you or By others. Choose Compact list, List, Small grid or Large grid. Sort in Spotify's order or alphabetically, by creator, album, date, length or release year where the data permits. Latest date uses the displayed date. It need not be the date added. List tools operate on loaded rows only.

Open a playlist, folder, saved collection or profile to see available artwork, owner, metadata and rows. Search and sort within the list. A playlist footer uses the total when known and otherwise reports loaded rows. Opening search in a playlist clears the kind filter and hides sorting. Back closes the field and returns to the top. A failed search in an owned playlist offers Add songs. A missing playlist can be private, removed or unreadable. Retry or inspect the original page.

An identified empty playlist offers discovery. An empty folder offers creation. A verified empty Your Episodes offers Find podcasts. Liked Songs uses "No songs to show yet" when the applet cannot read songs. A zero on a header can belong to the previous page. Select several toggles up to 20 distinct paths and offers actions common to the selection. Back clears selection. Changes still require Spotify. For duplicates, choose the exact copy there.

### Create and edit

- Create offers Playlist, Blend and Playlist folder. Guests see a sign-in reminder. Preparing a library change requires sign-in. Enter a name for a playlist or folder, or read how to invite someone to a Blend. Spotify can create a playlist immediately on its own Create command.
- An owned playlist offers Edit details, Add songs, Move to folder, Invite others and Delete. Edit details requires a name and accepts an optional description up to 300 characters. Leaving the description blank keeps the existing one. Cover changes and reordering stay on Spotify.
- Add songs searches for tracks or episodes and can show loaded recent and liked items. Pick or remove up to 20, check existing membership and distinguish identical names by address. Leaving can discard search results while keeping picks. Search again to restore the results.
- Choose a loaded folder or prepare a new one. Folders offer rename and a deletion question with a count when available. Check duplicate names and the fate of contained playlists on the site. Liked Songs can guide copying into a new playlist.
- Next shows instructions and copyable values where applicable. Check the account, open Spotify and complete the steps yourself. Saving, liking, pinning, following, changing roles or visibility, hiding, taste exclusions and removing items all follow this rule. A draft is local to the session. A pending change warning offers review without repeating the action.

## Artists and albums

Artists can show monthly listeners, Popular, play counts, releases, biography and outside links. Popular starts with up to five songs. Expand or collapse popular tracks and longer text. Filter labelled releases by Albums, Singles and EPs or Compilations. Discography opens a separate page with its own sort and layout. Fans also like and Appears on open their own loaded shelves. Back returns through the artist. An empty artist offers the original page.

Album headers can show artwork, linked artist, song count and total duration when all lengths are known. A partial list reports the first loaded songs. Tap the cover for a full-size view with Close and Back. Find in this album matches song or artist. Choose track order, title, artist or length. Clear a failed filter. Each credited artist can have a separate menu entry. More by links below the tracks can also open the artist. A current-song jump requires an unambiguous match in a complete album and clears a filter that hides the match when you choose the jump.

Public detail pages show known information while loading. Failure offers Try again and See it on Spotify. Some failures offer Spotify's other layout. This choice applies to details only.

## Podcasts, episodes and books

Open a show for its artwork, description, links, rating and episodes when supplied. About expands the description. A visible rating opens a star choice and instructions to finish on Spotify. Filter loaded episode titles, sort alphabetically or reverse site order with Oldest first. An unplayed option appears when the reader can distinguish rows by duration. Load more episodes requests another group. If nothing arrives, retry or use Spotify.

Episode detail separates Description, Chapters and Transcript. A missing description or unreadable transcript gets its own message. Search the loaded transcript by text. The reader accepts up to 48 timed lines and 100 chapter links within a shared size budget. Choosing a time asks before opening that moment on Spotify while native seeking is disabled. Check transcript and comments on the site when needed.

Books can link to authors and an author can list books. Search within loaded books or chapters. The reader accepts up to 32 books or 100 linked chapters per page. Available progress can identify a chapter to Continue. A sample or preview points to Spotify for access options. Spotify manages purchases and progress. A chapter tap still takes the disabled playback path.

## Player, queue and devices

The normal response to Play is "Playing is off in this version, so nothing was started". This also precedes the guest login prompt. Native starts, transport commands and unmute are disabled. A visible website can have its own player. A moving timeline can describe another device. No screen proves local speaker output.

The small bar can stay hidden before a site visit. Without a readable item it can point back to Spotify or describe uncertain output. With a current item it shows title, artwork and progress. Tap or drag it up to expand. Drag down or use Back to collapse. The device sheet explains the detected output or connection problem and leaves device selection and volume to Spotify. Queue needs a matching current item. Its waiting, inactive, unavailable and empty states differ. After a short wait a mismatch offers the site instead. A readable queue groups the current item, manual entries and continuation where Spotify identifies them. Tap a queue row for its menu. Move and Clear depend on the available controls and remain manual.

The player design includes pause, previous and next, shuffle, repeat, time preview by tap or drag, spoken skips and speed choices. These controls cannot operate transport in this build. The sleep timer sheet offers 5, 10, 15, 30, 45 or 60 minutes and an item end when known. A running timer offers Turn off. Undo cancels a new timer. Stopping the applet cancels it too. A timer setting does not enable playback.

The protected audio explanation, uncertain-start review, Stop overlay and automatic cutoff belong to the disabled start path. In that path, Not now keeps playback off. Opening the site for Android's question returns to a new Play request. An uncertain start asks the listener to check their devices and never automatically repeats the press. Future playback needs a new deliberate request, a verified account, the exact item and confirmed local output. Lyrics, automatic continuation, remote control and Android media controls remain open work.

## Profiles, settings and storage

Your account lists numbered profiles, current sign-in state, profile switching and Settings. Members can open their profile when identified, What's new, Recently played or Find people. Find people focuses Search in Profiles. Profile pages can show public playlists, Followers and Following. Prepare a display name on your own profile. Other profiles can offer Follow, Block or Report through Spotify.

Search Settings by name or section. Clearing the field restores the groups and member Log out. Confirming Log out opens Spotify, where the person completes it.

- **This applet** includes Moksha theme or Classic dark, Smaller through Largest text with System size, compact library, reduced motion, artist play counts, sleep timer and a mute preference where supported. Turning off that preference cannot enable sound.
- **On Spotify** includes Profile and account, Privacy and social, Notifications and a private session switch when detected. A private session notice offers End through Spotify. Prepare language, moving covers, streaming quality, even volume and explicit content choices locally. Next explains what to set there. Equalizer and Volume level lead to Audio quality guidance. Blocked people leads to Privacy and social.
- **On this phone** includes Storage, Moksha Settings and About. Confirm clearing cached covers to see freed bytes. Clear recent searches separately. The count includes both terms and opened results. Lists live in memory and the applet stores no songs. Moksha Settings manages browser choice and developer tools. About shows the installed version or a development label and opens the original site.

## Connection and recovery

A notice can offer cookie choices, an offer, login, review, retry or restart. A connection failure on the hidden page produces an animated row with Try again. Offline views can retain previously loaded rows while ownership holds. An offline retry waits for connectivity. On reconnect the applet checks which page is still requested before retrying. A second failure can require another tap.

Home can fail even with a connection. Try again requests a fresh load. Search and Library can remain usable. If the lists page closes or stops updating, restart can reopen it. A player page can fail independently. Recovery time depends on Spotify, browser startup and account proof.

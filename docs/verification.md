# Android verification

These results apply to the named builds and environments. A website visit establishes only what was visible on the site. Check [site behavior](site.md) for integration details and [open work](../TODO.md) before relying on a result.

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

## First Android search run

On db45911 a native album query returned multiple editions. The first result opened the expected five tracks. Cancel preserved the detail screen and Back restored the query and results. A second visit timed out and Retry restored the album. Confirming Open album reached the correct Spotify page. Play stayed idle when that navigation replaced the first player visit before consent.

On a cold start with the player opened first, the permission prompt appeared. After consent the existing item resumed. Search timed out during playback. The timer advanced from 2:41 to 4:31 during native browsing. The expanded player changed tracks automatically after 5:08 and the next timer advanced from 0:01 to 0:13 before pause. Sound, remote takeover and uninterrupted background output remain unconfirmed.

The next upgrade to 869fb98 opened the expected release on first search. Album Share opened the system chooser and Back dismissed it without sending. The first visit exposed the protected-media prompt. After consent the paused position returned. The album reopened while the music timer advanced. Repeating the same search still timed out before the result list appeared. Returning to the player showed the timer at 1:22, up from 0:13. It paused at 1:33. A subsequent change keeps confirmed results when the query has not changed. Test a different query as well.

## Filter return and frame baseline

On the 869fb98 default Dev build, the album and track Share buttons each opened Android's chooser. Both checks stopped at Cancel. After the keyboard was dismissed, a filtered album retained one matching row through a player visit and Back. The keyboard stayed closed. Repeat search also timed out with playback paused.

On Android 11 the same filtered album, paused player and Back journey recorded 12 of 49, 10 of 51 and 27 of 52 janky frames. Each run used the change in Android's cumulative frame counters, with three seconds on each screen. The larger run mixed search, Android chooser, keyboard and website interactions and had 572 janky frames in 1,503. This was a debuggable build with no controlled compilation profile. These counters do not measure time to first live content or audio continuity. Repeat the isolated journey after the foreground drawing change before drawing a conclusion.

## Album covers and player visits on Android 11

On f7ba22d, repeating a confirmed query reused the current list. An edited term opened a seven-track album before the first player visit. Returning after an interrupted search also produced results. A changed query during playback timed out. The timer advanced from 1:33 to 2:29, then paused. Retrying while paused timed out as well. The timeout alone does not establish a playback conflict or an empty list.

After an in-place upgrade to 0e31c89, the first album result opened five tracks. The native cover loaded, enlarged on tap and closed on tap. Spotify asked again for the protected media identifier after the confirmed album navigation. Closing the website and backing out of results returned to the native album with its cover. Filtering by one word left one row. The keyboard stayed dismissed and the same row remained after each player visit.

Repeating the filtered-album checks with the same three-second waits gave 27 of 53, 28 of 51 and 26 of 52 janky frames. A fourth run gave 22 of 50. The first three runs totalled 81 of 156, compared with 49 of 152 on 869fb98. These builds also differ in artwork and search code. This result does not isolate the effect of the background change. The app-wide frame summary counted no slow bitmap uploads. Only two detailed frame samples were available after each diagnostic read, too few to attribute the delay.

Three further runs on 0e31c89 sampled each direction separately. Opening the paused player accounted for 59 janky frames out of 67 and 10 missed deadlines. Closing it accounted for 14 out of 87 and 9 missed deadlines. Keep these counters separate. Android counted many more frames as janky on entry while deadline misses differed by only one. The same build timed out on a changed query after leaving search, opening the player and returning to search. No empty state was confirmed.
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



## Samsung on 2619814

Reloading after a missed protected-media prompt and granting the request restored the signed-in player. After a visit to another app, Back showed Browser muted and an unconfirmed pause. Restore browser sound cleared the muted state. This confirms the browser report only. No acoustic check or Connect transfer. The next revision remembers mute intent across recreation, slows idle polling and supports enabled, labelled Shuffle and Repeat controls only with a matching local player. Verify item changes and reject stale labels before claiming these controls work.

## Samsung on b6784f3

The player reopened under the existing profile and displayed signed-in Home, Search and Library after the visible protected-media permission. Back followed by Home & Library from this page and Retry did not yield a unique visible account widget. No private rows appeared. This blocks native library verification on that layout. Opening Spotify remains available. Never infer account identity from the playlist creator or a public profile.

On a3ff351 the collection can filter loaded rows by type and sort titles without changing site order. Filters return only after matching owner proof. Opening a destination still needs a fresh confirmation. Album retry keeps its local filter. The episode transport recognizes English timed skips on the matching local player. A jump requires an unchanged item and agreement with the expected position. Check both directions, an unavailable control, a changed item and a Connect mirror on a supported device. No local sound claim.

Revision 5591d81 distinguishes track identity from a redraw of the same player. Confirm a rejected command clears its warning after a valid read without replaying the tap. Test an actual time jump on local episode media. A muted player retains Pause if the current local status supplies it. Restore sound requires an explicit tap on the native screen or a choice in the player. The mobile library fallback explains missing proof. Sorting and filtering never make a site mutation.

## Samsung on 5591d81

An in-place upgrade retained the selected profile. Restore sound appeared over the visible muted player. Following a missed protected-media prompt, Reload and the exact-origin permission brought back Home, Search and Library. Searching for piano after the player visit preserved the term but the separate context again showed Playback disabled. Chose Reload player with search and confirmed Open search. Another disabled page required Reload. The website displayed the search categories. Back produced ten native result buttons without typing the term again. The first opened the native track filter and track rows.

This recovery can replace the playing document. Keep confirmation in place. No proof of local audio, queue edits, native library access on mobile, hardware interruption handling or uninterrupted playback through this reload.

## Samsung on 387760a and 0a9c7d3

On 387760a, after a visible player visit and consent, Search returned ten visible piano album buttons and ten for a changed jazz query. No separate recovery button or retyping in the website. A jazz result opened the native track list and filter. This uses the player route after a visit. A retained row from a different route cannot establish freshness. While paused, the website owns playback commands because an old local element can remain at a Connect handoff position.

On 0a9c7d3, Home showed the player entry, current profile and bottom navigation. The existing mute reminder remained visible. Search for piano, Library and Search restored the query and visible album rows. Library exposed Retry and no private data without proof. Opening an album, selecting Home and returning to Search restored the album and its filter. The Home screen provides native destinations. Recommendations, native library content on the mobile account layout and local speaker output remain unverified.

## Samsung public artist lookup

On cf146b7 search for Kind of Blue returned native albums. A track on the first result offered Releases by Miles Davis. The artist screen could not confirm the page. Back restored the original album and track filter.

On 1ee1f1c the same journey reached Visible releases with seven linked albums. Opening the first displayed a native track list and filter. Back restored the seven artist links and Refresh releases. No playback or external share. The address check accepts a matching canonical link or, when absent, a matching initial navigation address. The current route and a unique heading matching the selected credit are required. This run did not identify which condition prevented the earlier lookup.

The list waits for 800 ms of stability, accepts at most 24 links from recognized English release sections and can miss later additions. Refresh starts a fresh lookup. Verify another locale, a long discography and changes to the signed-in player before claiming broader coverage.

## Samsung on ce9008f and d71d30d

Kind of Blue returned five tracks. So What → Releases by Miles Davis showed eight release buttons. Opening a Kind of Blue release restored its track filter. Back returned to the eight releases. No Popular heading appeared in the native artist list. Artist scroll restoration with enough rows, an empty artist and interrupted rendering remain open.

The adapter now records current search rows before manual taps, edits and Enter on a search page. Each returned result must have been observed on this exact route. A programmatic route change before the first observation can still require a reset. Three consecutive missing transport reads retire an unanswered command with a dismissible warning. No device command timeout was induced.

The desktop Science Vs show page separated All Episodes from About. The first six visible episode links lived below the show-all-episode-list marker in an infinite scroll list. The native Podcast link field accepts a Spotify show URL, strips the query when choosing the route and waits for a verified show with visible episode links. On d71d30d the same public link reached Retry on the phone. No live episode list or playback claim.

## Samsung on 0b9ac61 and be33fc2

The same public Science Vs link returned 11 native episodes on mobile without the desktop fallback. The filter “the” reduced the list to three entries. Each offered Share episode. Back to search preserved the song query. No share was sent. Paid chapters, long shows, partially played items and resuming playback still need checks.

The query So What Miles Davis reached the matching input on Songs but timed out. On be33fc2 the app confirmed it could not identify a single results list. That condition is distinct from no matches.

1118ce3 adds another track markup check. The installed build for these observations remains be33fc2. Do not mark Songs or local playback verified.

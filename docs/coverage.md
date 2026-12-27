# Android coverage

Problem ID: applet-integration
Problem: Integrate and verify the three Android applets
Spirit animal: 🦦 Otter

See [the website inventory](website-map.md), [plan](plan.md) and [follow-ups](../TODO.md). “Site” means a visible visit. A site capability still needs native work wherever the plan calls for it. Earlier phone observations apply only to the named source builds.

| Journey | Implementation | Samsung evidence and remaining acceptance |
| --- | --- | --- |
| Sign-in and consent | Visible site, isolated profile, HTTPS player opt-in | Source build signed in and showed consent. Recheck continuity on upgrade and dismissal during navigation. |
| Search, category, recovery | Native album results. Route, field and row checks. Explicit site fallback | Earlier album return worked. A second browser reported Playback disabled after visiting the player. Verify rapid edits, no-reload return and retry without losing the term. |
| Releases, artists, tracks | Native album list and filter, artwork and sharing. Track starts in the site. Search albums link credited artists to a bounded native public release list. Full artist profile on site | Short album passed previously. Verify long lists, duplicates, scroll, artwork cancellation and the public share preview without sending. |
| Home, discovery, recommendations and profiles | Home links from the current page only if a unique visible account widget proves the owner. Remaining discovery and social features on site | Prove ownership first. Require matching shelves, profile, followers and following. Clear private UI on uncertainty. |
| Library, likes, saved albums, playlist folders, collaboration | Read-only native links on supported collection and playlist pages after proof. No native mutations | Verify read-only saved state and duplicate occurrence identity. Keep edits at confirmation. |
| Player, local output and Connect | Native controls require a unique local media clock and state-labelled buttons for shuffle or repeat. Site for devices, volume, lyrics, seek and queue | Source timers advanced. Output direction, sound and native command effects remain unproven. Never issue commands against a mirror. |
| Podcasts, audiobooks and chapters | Site, subject to entitlement | Source podcast timer advanced. Check accessible episodes, transcripts, speed and chapter boundaries without a purchase. |
| Notifications, history, settings and social sharing | Site except native album and track links | Compare destinations without sending or modifying settings. |
| Interruptions and recovery | Local pause attempts on stop and noisy output, hidden-document guard. No background service | Verify delayed starts, renderer loss, process restart, wired and Bluetooth interruption. No lock-screen or background claim. |

## Samsung on 3ad25a9

The visible player showed Playback disabled after a missed consent request. Reload and explicit consent on the approved origin restored Home, Search and Library. Native search after that visit detected Playback disabled in the second context. Search without reloading preserved the player. Repeating the piano query on the website and choosing Albums returned ten visible native result buttons. The first opened the track filter and a full-album link. This remains a manual handoff. Returning album labels and transport controls currently require English. A detached player or an iframe does not supply a trusted local clock, so a local browser mute is requested independently of pause after a player visit. Only Restore browser sound requests unmute. Silence on this provider, continued streaming and physical headset behavior need verification.

## Samsung on 2619814

Reloading after a missed protected-media prompt and granting the request restored the signed-in player. After a visit to another app, Back showed Browser muted and an unconfirmed pause. Restore browser sound cleared the muted state. This confirms the browser report only. No acoustic check or Connect transfer. The next revision remembers mute intent across recreation, slows idle polling and supports enabled, labelled Shuffle and Repeat controls only with a matching local player. Verify item changes and reject stale labels before claiming these controls work.

## Current-page collection

After visiting Spotify, choose Home & Library from this page. Read at most 100 loaded links. Only a unique visible profile link inside Spotify’s account widget can establish ownership. Exclude company navigation, hidden items, overlays, unrelated hosts and unrecognized destinations. A playlist creator cannot identify the signed-in account. The current page can include recommendations. Do not infer that an item was saved or that the list is complete. Mobile widget availability, account loss, rapid return and filtered lists need phone evidence.

## Samsung on b6784f3

The player reopened under the existing profile and displayed signed-in Home, Search and Library after the visible protected-media permission. Back followed by Home & Library from this page and Retry did not yield a unique visible account widget. No private rows appeared. This blocks native library verification on that layout. Opening Spotify remains available. Never infer account identity from the playlist creator or a public profile.

On a3ff351 the collection can filter loaded rows by type and sort titles without changing site order. Filters return only after matching owner proof. Opening a destination still needs a fresh confirmation. Album retry keeps its local filter. The episode transport recognizes English timed skips on the matching local player. A jump requires an unchanged item and agreement with the expected position. Check both directions, an unavailable control, a changed item and a Connect mirror on a supported device. No local sound claim.

Revision 5591d81 distinguishes track identity from a redraw of the same player. Confirm a rejected command clears its warning after a valid read without replaying the tap. Test an actual time jump on local episode media. A muted player retains Pause if the current local status supplies it. Restore sound requires an explicit tap on the native screen or a choice in the player. The mobile library fallback explains missing proof. Sorting and filtering never make a site mutation.

## Samsung on 5591d81

An in-place upgrade retained the selected profile. Restore sound appeared over the visible muted player. Following a missed protected-media prompt, Reload and the exact-origin permission brought back Home, Search and Library. Searching for piano after the player visit preserved the term but the separate context again showed Playback disabled. Chose Reload player with search and confirmed Open search. Another disabled page required Reload. The website displayed the search categories. Back produced ten native result buttons without typing the term again. The first opened the native track filter and track rows.

This recovery can replace the playing document. Keep confirmation in place. No proof of local audio, queue edits, native library access on mobile, hardware interruption handling or uninterrupted playback through this reload.

## Samsung on 6068351

A missed visible permission still needed Reload and explicit consent from the player origin. Profile 1 reached Home and Library. Back, Search albums and Try player search returned ten visible native album buttons for piano. Changing the term to jazz and using the same action returned ten different visible rows. The first jazz result opened native tracks and Filter loaded tracks. No retyping in Spotify or full player reload between searches. This is a paused browsing check. Sound and song continuity through a query remain open.

The separate browser still reported Playback disabled on 8e3c192. That build's first in-player search worked, but the second retained the old site input. The native list stayed empty and the second term remained editable. The new route waits for the search landing page between different album queries. It reads public results only after matching the current term, field, route and list. A failed account check cannot establish a private session. Manual site search and the confirmed full reload remain separate options. Revision 846f796 also retires a stale warning after a change of item. Recheck with actual local playback.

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

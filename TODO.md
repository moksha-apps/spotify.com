# Spotify work list

This inventory covers the applet at `2a4b725` on 30 December 2026. Read the [product spec](SPEC.md) for behavior and [verification notes](docs/verification.md) for the evidence. The [screen inventory](#screen-inventory) and [flow inventory](#flow-inventory) count different things. Keep a screen's status separate from whether someone completed the whole task on a phone.

| Inventory | Done | Partial | Website handoff | Blocked | Blocked in part | Total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Screens | 22 | 147 | 50 | 56 | 0 | 275 |
| Flows | 2 | 29 | 20 | 12 | 26 | 89 |

Done means the applet implements that screen or flow within the shared limits below. Partial means some parts exist. For playback this includes screens that cannot be exercised with sound. Handoff means the person finishes on Spotify, where availability varies. Blocked means a required signal, permission or capability is missing. A flow blocked in part still has usable steps. Screen numbers retain the audit numbering, including row 17. Flow numbers follow the product journeys.

Across all screens there are no audio downloads, row or player-bar Save shortcuts, device button on the small bar or list-header Shuffle. Play and unmute are off. A menu, selection, draft or confirmation never counts as a completed Spotify change.

## Done and checked

- [x] ✅ The applet separates local profile selection, guest browsing and verified private lists. It keeps a navigation stack per tab and opens artist shelves as separate pages.
- [x] ✅ Changing search words drops the old native results. Removing or hiding just one old link no longer releases the remaining unchanged links. The [search reader](search.ts) still has the limits below.
- [x] ✅ F2 no longer treats a zero carried over from another list as proof of empty Liked Songs. F3 now routes Blocked people to Privacy and social. Volume level and Equalizer lead to Audio quality for guidance.
- [x] ✅ Two consecutive public searches returned relevant groups on the current phone build without a crash or audible sound. This checks one sequence. See [the exact scope](docs/verification.md#current-dev-build).

## Decisions waiting for the developer

- [ ] Decide how to answer Android's protected audio question and whether to authorize a supervised sound check. Keep playback checks on hold until the safety work below also passes. A website visit can prompt independently of the disabled native player.
- [ ] Decide what may stay visible during a sign-in re-check. Private content disappears immediately today. Any retained view needs current proof before it can reveal private rows or accept input.
- [ ] Approve the proposed rewrite of 16 cases and removal of five in [actions.test.mjs](actions.test.mjs). The page suite has **62 passes and 21 known failures**. Reconcile each obsolete expectation with disabled writes and rerun the full suite before claiming it passes.
- [ ] Choose the starting Android version name and code. The manifest revision and SDK dependency are separate. Decide whether the product should keep multiple isolated local profiles or present only one.

## Due in priority order

Kotlin filenames below refer to [the applet source directory](src/main/java/applet/). TypeScript files and page tests are at the repository root. Each item ends with the evidence needed to close it.

### 1. Protect search results and private content

- [ ] ⚠️ A fully recreated stale list can pass as current. In `search.ts`, `page.ts`, `Catalog.kt` and `Search.kt`, bind the list itself to the submitted words and category if Spotify supplies a reliable marker. The address, field and chips can all say B while new elements still contain A. Keep ambiguous rows untappable. Check full replacement, a partial deletion, hidden rows, mixed lists and legitimate shared results. Today a shared destination can disappear while any old element remains.
- [ ] ⚠️ F1. Retrying the same query can time out repeatedly. A reused no-results heading, identical rows or absent category links can leave the answer unread. A retry at the same address can reread the same document. Make explicit retry obtain a fresh answer without silently sending the term again. Accept an empty result only for the requested category and query. Verify two consecutive empty categories, repeated identical results, late replies, cancellation and site return.
- [ ] In `SearchScreen.kt`, give a person with typed text and no history a hint to press Search. Preserve explicit submission and guest consent. Verify no member typing leaves the field before submission, including after an account change or delayed navigation.
- [ ] In `Site.kt`, `Shell.kt` and `Lists.kt`, keep the pending state while the requested load is running. "Spotify hasn't said who's signed in" can appear too early. Show it only once the check ends without proof. In `account.ts`, keep "Log out" as evidence of menu structure only. A stale menu, an unrelated profile or disagreement between pages must never reveal a library.
- [ ] In `Profiles.kt` and `MainActivity.kt`, verify first save, a missing selection, unreadable notes, a failed backup, a failed switch and restart. Recovery must preserve existing slots and unresolved receipts, stop when a copy fails and never silently select another sign-in.

### 2. Recover without losing place

- [ ] Start offline on a phone. Check that the animated connection row in `Shell.kt` leaves the title visible, takes Try again and disappears on recovery. Check TalkBack and a simultaneous failure of the player page. `MainActivity.kt` finds the hidden SDK notice by its text using `moksha_offline`. A renamed resource can silence the row. Ask the SDK for a load-failure signal and use it instead. Its own player notice can still shift the screen abruptly.
- [ ] Check `Site.kt` with failed Home, Try again while offline, then reconnect. The still-requested foreground page should reload once. A different destination should receive no stale reload. Check leaving and returning before reconnect separately. A second failure must leave a deliberate way forward.
- [ ] Restore shelves in `App.kt` and `Nav.kt`. The saved paths omit artist child shelves and lose the name of a Home shelf. After Android recreation, restore the right parent, shelf, filter and position for the same owner. Back should return through the shelf once. Drop invalid or replaced shelves safely.
- [ ] F2 remains partial. `collection.ts` cannot prove empty Liked Songs. Keep "No songs to show yet" in `Lists.kt` until a settled marker identifies this collection. Check an empty playlist followed by populated likes, a genuinely empty collection and a slow redraw. Only the confirmed empty collection should reach the invitation in `ListScreen.kt`.

### 3. Resolve these blockers before any sound trial

The applet and page both refuse playback. Keep those checks in place. A moving clock, a neutral Connect button and a successful simulation cannot establish audible local playback.

- [ ] **SDK delivery prerequisite.** A coordinate press can land in a replacement document after the last applet check. At dispatch the SDK must verify the expected document, hidden state and absolute deadline together with delivery. Every new hidden document must reject unannounced trusted input from its first script. Prove that a document swap, late dispatch or cancellation cannot deliver the press elsewhere. The listener in `playback.ts` covers only its own document.
- [ ] **S1.** In `output.ts` and `Output.kt`, reject unexplained device buttons or pickers inside main content, including a named output alongside a neutral button. Exempt only known content rows and a proven search listbox. Verify both idle layouts and conflicting Connect, Cast and local indications.
- [ ] **S2.** In `playback.ts` and `Playing.kt`, require the control or its immediate owner to identify the exact occurrence and action. A single link beside a generic Play, a stale button or a title with an unchecked artist suffix is insufficient. Require a corresponding Pause state on that occurrence. Observe the live labelled controls first. The observed idle phone Home lacked a labelled row Play. Album and playlist layouts still need observation.
- [ ] **S3 verification.** `Attempt.kt` and `Playing.kt` record a start before dispatch and compare the submission before clearing it. Check actual restart after interruption, failed storage, cancellation and rejection. A read through the same preferences object cannot prove durability. Review must never replay a doubtful press or clear a newer one.
- [ ] **S4.** In `sight.ts`, `Attempt.kt`, `Playing.kt` and `Sound.kt`, bind the media element to the item independently of a nearby title and similar clocks. Reject a gap in the observations. Enforce freshness when unmute takes effect, including a delayed final read and delayed unmute. A later check comes too late to prevent sound.
- [ ] **S5.** In `Sound.kt` and `MainActivity.kt`, measure actual silence at an early end with missing replies and slow mute. The watchdog can wait over 1.5 seconds and closure can take another second. Meet the single-song cutoff at the real boundary, including detection and mute time. Keep automatic continuation off. A single song should lose at most its final second. Before allowing continuation, verify the next item in advance and the proposed 1.5-second limit across a natural end.
- [ ] **S6 verification.** Check Stop above questions, sheets and the keyboard in `Shell.kt`. Verify focus loss, backgrounding, unplugging, a stalled UI thread, failed mute and a late unmute. Require actual silence and a fresh deliberate start after return.

### 4. Keep changes on Spotify until each one is proven

- [ ] Review one action and item type at a time in `actions.ts`, `popup.ts`, `Actions.kt` and `Menus.kt`. Observe exact live markup for the control, target, account and resulting state before enabling either allowlist. A title alone cannot select a playlist, a generic save can mean another list and a confirmation can omit the item. Verify duplicates, refusal, interruption, expiry and account changes without replay. Require a proven inverse before offering Undo.
- [ ] Leave creation, invitations, roles, moves, edits, ratings, private sessions and deletion on the site. In `Drafts.kt` check ambiguous names, selection limits, cancellation and returning to an unfinished draft. Verify playlist order and individual occurrences before considering batch removal or reordering. Photo and cover upload would also need file access.
- [ ] Keep authentication, password recovery, plan changes, payment, purchases, ticket sellers and reporting with their providers. Check destination, cancellation and return. Do not promise a seller, plan entitlement, a four-pin limit, seven-day invitations, 90-day recovery, six-hour private sessions or a monthly lyrics quota without site evidence.

### 5. Finish the remaining screens and verify them on a device

Use the gaps in each table below as acceptance criteria. Keep a separate device result for each verified journey. For missing site data, first observe a reliable signal on the relevant layout and account state. For SDK-owned browser behavior, verify the host capability before adding an applet control.

- [ ] Repeat first use, failed login, guest Library and Create, expiry, conflicting pages, profile switching and rotation. Check both themes, all text sizes, reduced motion, keyboard focus, TalkBack, offline font notices and browser changes. Compare guest, free and paid access only where available. No private row, draft or history should cross profiles.
- [ ] Submit three unrelated searches, repeat the last twice and switch through every category and back. Test no results, suggestions, history removal, a changed term on return, offline matches and interruption. Check the first touch during a transition and after a cold start.
- [ ] Walk Home, Recents, news, concerts, profiles, a long Library, folders, an empty playlist, duplicate tracks and all four layouts. Verify playlist counts, a failed filter, artist shelves, cancelled Back and return to the same row across tabs.
- [ ] Check long albums, missing art, other locales, linked artists, shows, episode pagination, transcripts, chapters, authors, samples and locked books. Verify that a wrong episode or missing panel never supplies another item's cues. Cancel sharing without sending. Check cache bytes after clearing. During fast scrolling, cancelled cover reads should release their slots. A transient network error should get one delayed retry.
- [ ] After clearance only, verify refusal and recovery from protected audio prompts, local speaker output for 30 seconds, pause, seek, ads, remote mirrors and interruptions. Test transitions over ten minutes only after continuation is separately safe. Check skips, speed, repeat, shuffle, timer cancellation, queue identity, headset and lock-screen behavior against actual output.
- [ ] Compare the same cold start, scrolling, tab changes, player entry and return on matched builds. Separate first display, first live rows, late frames and sound continuity. Record cold and warm host timings separately. A host timing threshold does not measure phone input latency.

## Screen inventory

### Entry and account

[Welcome.kt](src/main/java/applet/Welcome.kt), [MainActivity.kt](src/main/java/applet/MainActivity.kt), [Profiles.kt](src/main/java/applet/Profiles.kt), [Site.kt](src/main/java/applet/Site.kt), [account.ts](account.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 9. Welcome | ✅ Done | Scroll the introduction. Log in or look around first. |
| 10. Log in on Spotify's page | Partial | Spotify owns login. Close its page to return. No separate Cancel footer. |
| 11. Login did not finish | Partial | Retry appears in a message instead of a dedicated screen. |
| 12. Setting up | Blocked | Spotify supplies no distinct completion signal for each setup step. |
| 13. Allow protected audio | Blocked | The explanation exists behind the playback switch. |
| 14. Playback is off | Partial | Play gives an off message. The consent refusal path is inactive. |
| 15. Playback won't start | Partial | The failure message and site shortcut require an enabled start. |
| 16. Looking around, signed out | ✅ Done | Explore public shortcuts without member filters. |
| 17. Log in to listen | Partial | The off message prevents the guest login question from opening. |
| 18. Session ended | Partial | Log in again. Old private lists disappear immediately. |
| 19. Account menu | Partial | Numbered profiles replace the picture, name and plan summary. |
| 20. Private session on | Handoff | The banner can reflect a detected session. End opens Spotify. |
| 21. Account page | Partial | Confirm a profile or settings visit. Verify the plan destination and return. |
| 22. Log out | Partial | Confirm the visit, then choose Log out on the site. |

### Home, history and news

[HomeScreen.kt](src/main/java/applet/HomeScreen.kt), [ListScreen.kt](src/main/java/applet/ListScreen.kt), [Site.kt](src/main/java/applet/Site.kt), [collection.ts](collection.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 23. Home | Partial | Quick links and shelves depend on what Spotify loads. |
| 24. Further down | Partial | Scroll through loaded shelves. Recents has a separate page. |
| 25. Music only | Partial | The filter includes playlists whose contents can mix kinds. |
| 26. Podcasts only | Partial | Filter shows and episodes. No remaining-time shelf. |
| 27. Audiobooks only | Partial | Filter identified books. No remaining-time shelf. |
| 28. A shelf, opened | Partial | Open the loaded cards. Mix descriptions are missing. |
| 29. A mix made for you | Partial | Playlist view lacks a personalization line and refresh date. |
| 30. Recents | Partial | Loaded history lacks day groups and play counts. |
| 31. A group opened | Blocked | Rows carry no reliable group or play date. |
| 32. Songs only | Partial | Filter mixed rows by kind. Day groups are missing. |
| 33. Nothing played yet | Partial | No readable rows cannot establish empty history. |
| 34. What's new, music | Partial | No This week or Earlier groups. |
| 35. What's new, podcasts | Partial | No date groups or remaining time. |
| 36. Nothing new | Partial | The message omits filters when there is nothing to narrow. |
| 37. Listening activity | Blocked | No verified activity panel for a signed-in session. |
| 38. No activity | Blocked | No verified empty marker for that panel. |
| 39. Find people | Partial | Profile search lacks social recommendations. |

### Menus and sharing

[Menus.kt](src/main/java/applet/Menus.kt), [Sharing.kt](src/main/java/applet/Sharing.kt), [Drafts.kt](src/main/java/applet/Drafts.kt), [Actions.kt](src/main/java/applet/Actions.kt), [actions.ts](actions.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 40. Song menu | Partial | Actions vary by page. No verified radio command. |
| 41. Added to Liked Songs | Handoff | A generic save cannot confirm membership in Liked Songs. |
| 42. Add to playlist | Handoff | Playlist names alone cannot identify the destination. |
| 43. Added to a playlist | Handoff | The confirmation can omit the playlist identity. |
| 44. Already in the playlist | Handoff | Resolve the duplicate in Spotify's picker. |
| 45. Removed from Liked Songs | Handoff | The menu can omit the song identity. |
| 46. Added to queue | Blocked | No eligible Add to queue control in the observed menu. |
| 47. Left out of taste profile | Handoff | The result can omit the affected song. |
| 48. Song radio | Blocked | No verified radio destination or control. |
| 49. More than one artist | Partial | Album credits link artists without assigning roles. |
| 50. Song credits | Handoff | Read performers here. Check writers and producers on Spotify. |
| 51. Menu for an album, artist or show | Partial | No reliable queue or radio shortcut. |
| 52. Share | Partial | Copy a link or embed, or open Android sharing. No scannable code. |
| 53. Share with a code | Blocked | No supplied code image or encoder. |
| 54. Link copied | ✅ Done | Copying the public address acknowledges success. |

### Home recovery

[Shell.kt](src/main/java/applet/Shell.kt), [Lists.kt](src/main/java/applet/Lists.kt), [Site.kt](src/main/java/applet/Site.kt), [MainActivity.kt](src/main/java/applet/MainActivity.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 55. Loading | Partial | Placeholder shelves precede the available filters. |
| 56. Offline | Partial | Only loaded rows remain while ownership holds. No restart cache. |
| 57. Home didn't load | ✅ Done | Try again or open the site beneath the Home heading. |
| 58. Applet needs an update | Partial | An unreadable page gets the general failure view. |
| 59. Original page | ✅ Done | Open the visible Spotify page. |
| 60. Not available here | ✅ Done | Close or search Songs for another version. |

### Browse and events

[SearchScreen.kt](src/main/java/applet/SearchScreen.kt), [ListScreen.kt](src/main/java/applet/ListScreen.kt), [MainActivity.kt](src/main/java/applet/MainActivity.kt), [collection.ts](collection.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 61. Search and browse | Partial | Topic tiles submit searches. |
| 62. A genre | Partial | Linked genres use a list without a custom header. |
| 63. Live events | Partial | Filter loaded events only. No location detection. |
| 64. Change place | Partial | Type a city or venue to filter loaded venue text. No city directory. |
| 65. An event | Blocked | Use the item menu for Spotify. No verified native event detail reader. |
| 66. Tickets with the event | Blocked | No verified seller link tied to the event. |
| 67. Event pulled up | Blocked | The SDK controls browser sheet expansion. |
| 68. Tucked while reading | Blocked | The SDK controls browser sheet collapse. |
| 69. Page options | Blocked | The SDK owns the outside page menu. |
| 70. Page won't open | Partial | Copy the address where offered. Browser failures belong to the SDK. |

### Search

[SearchScreen.kt](src/main/java/applet/SearchScreen.kt), [Search.kt](src/main/java/applet/Search.kt), [SearchKind.kt](src/main/java/applet/SearchKind.kt), [search.ts](search.ts), [page.ts](page.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 71. Search opened | Partial | Opened results and terms last only within the visit. |
| 72. Clear recent searches | Partial | Remove entries or confirm clearing. Opened items also have menus. |
| 73. No recent searches | ✅ Done | The empty field explains history. Typed text can leave blank space. |
| 74. Suggestions | Partial | Confirmed guests can request results while typing. No word completion. |
| 75. All results | Partial | The first accepted hit gets the top card without a separate ranking check. |
| 76. Songs | Partial | Song rows lack direct Save. |
| 77. Artists | ✅ Done | Artist rows open the artist page. |
| 78. Playlists | ✅ Done | Grid uses creator attribution when supplied. |
| 79. Albums | Partial | Album results lack a reliable year. |
| 80. Podcasts and shows | Partial | Follow requires the item menu or site. |
| 81. Episodes | Partial | Date and progress depend on row metadata. |
| 82. Audiobooks | Partial | No plan note beside results. |
| 83. Profiles | Partial | Follow takes a separate step. |
| 84. Genres and moods | Partial | Rows replace colored tiles. Verify on the phone. |
| 85. Searching | ✅ Done | Six placeholder rows indicate a pending answer. |
| 86. No results | ✅ Done | A confirmed miss names the words. All hides its tabs on a miss. |
| 87. Search while offline | Partial | Only previously loaded titles and creators can match. |
| 88. Search failed | Partial | An ordinary failed retry leaves site search. Stopped searches differ. |

### Library

[LibraryScreen.kt](src/main/java/applet/LibraryScreen.kt), [Lists.kt](src/main/java/applet/Lists.kt), [Site.kt](src/main/java/applet/Site.kt), [library.ts](library.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 89. Library | Partial | No pinned grouping, dependable folder counts or recency sort. |
| 90. Playlists | Partial | Filter by ownership. No separate Spotify category. |
| 91. Playlists by you | Partial | By you and By others depend on identified ownership. |
| 92. Artists | ✅ Done | Filter loaded artists while keeping the controls. |
| 93. Albums | ✅ Done | Show albums in the selected layout. |
| 94. Podcasts | Partial | No reliable new-episode note or date. |
| 95. Audiobooks | Partial | No remaining time on library rows. |
| 96. Sort | Partial | Spotify order replaces explicit recency and custom order. |
| 97. Layout | ✅ Done | Choose compact, list, small grid or large grid. |
| 98. Compact list | Partial | Names omit covers and folder totals can be absent. |
| 99. Small grid | ✅ Done | Three tiles fit each complete row. |
| 100. Large grid | Partial | Folder counts can be missing. |
| 101. Search the library | ✅ Done | A focused field and Back replace the heading. |
| 102. Nothing in the library | ✅ Done | A failed local lookup offers a Spotify search. |
| 103. A new library | Partial | No rows offers creation, podcast discovery or retry without proving emptiness. |
| 104. Loading | Partial | Placeholder rows stand in for filters and content. |
| 105. Item menu | Partial | Pin, remove and move finish on the site. |
| 106. Removed | Handoff | Verify removal against the exact release there. |
| 107. Added to library | Handoff | Verify the saved release in Spotify's library. |
| 108. Pinned | Handoff | Pin or unpin there when offered. |
| 109. Too many pins | Blocked | No verified limit message or maximum. |

### Create and folders

[QueueScreen.kt](src/main/java/applet/QueueScreen.kt), [Drafts.kt](src/main/java/applet/Drafts.kt), [ListScreen.kt](src/main/java/applet/ListScreen.kt), [Menus.kt](src/main/java/applet/Menus.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 110. Create | ✅ Done | Choose Playlist, Blend or Playlist folder. |
| 111. Name the playlist | Handoff | Prepare the name and follow the steps on Spotify. |
| 112. A new, empty playlist | Blocked | No verified transition linking creation to the new empty list. |
| 113. Invite to a Blend | Handoff | Read the steps and send the invitation there. |
| 114. Invitation waiting | Blocked | No verified pending invitation state. |
| 115. A Blend | Blocked | No verified shared song or taste match. |
| 116. New folder | Handoff | Enter a folder name and finish on Spotify. |
| 117. A folder | Partial | Count depends on the library row. Creation leaves the applet. |
| 118. An empty folder | Partial | Make a playlist starts a handoff. |
| 119. Folder menu | Handoff | Rename and delete use site instructions. Pin availability varies. |
| 120. Rename folder | Handoff | Prepare the replacement name. |
| 121. Delete folder | Handoff | Review the count if known and confirm consequences there. |
| 122. Folder deleted | Blocked | No verified deletion result or disposition of contained playlists. |
| 123. Move to folder | Handoff | Choose among loaded folders and check duplicate names there. |

### Saved music and offline access

[Lists.kt](src/main/java/applet/Lists.kt), [ListScreen.kt](src/main/java/applet/ListScreen.kt), [Drafts.kt](src/main/java/applet/Drafts.kt), [collection.ts](collection.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 124. Liked Songs | Partial | No mood controls or playback. |
| 125. Liked Songs, one mood | Blocked | No reliable mood labels in the reader. |
| 126. No liked songs | Partial | "No songs to show yet" remains until emptiness can be proven. |
| 127. Liked Songs menu | Handoff | Copy into a new playlist through manual steps. |
| 128. Downloads | Blocked | Song files are outside scope. The proposed list switch has no persistent store. |
| 129. List kept | Blocked | Needs encrypted list storage with renewed owner proof. |
| 130. Kept on this phone | Blocked | No persistent offline list inventory. |

### Playlists

[ListScreen.kt](src/main/java/applet/ListScreen.kt), [Lists.kt](src/main/java/applet/Lists.kt), [Drafts.kt](src/main/java/applet/Drafts.kt), [Menus.kt](src/main/java/applet/Menus.kt), [collection.ts](collection.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 131. A playlist you own | Partial | Header lacks reliable visibility and total duration. |
| 132. Playing from it | Partial | No active playback. Header limits also apply here. |
| 133. Playlist menu | Partial | No direct reorder or queue command. |
| 134. Sort | Partial | Sort loaded metadata. No manual order editor. |
| 135. Sorted by date added | Partial | Latest date cannot establish when a song was added. |
| 136. Search inside | Partial | The footer uses a whole-list total only when known. |
| 137. No match inside | Partial | The empty illustration offers Add songs. Completion is manual. |
| 138. Song in your playlist | Partial | Changes open Spotify. No radio. |
| 139. Song removed | Handoff | Identify the right occurrence on the site. |
| 140. Reorder and remove | Handoff | Use Spotify's order controls if available. |
| 141. Songs picked | Handoff | Choose up to 20 distinct paths. No native batch writes. |
| 142. Duplicates | Handoff | The count covers loaded copies. Choose the exact one there. |
| 143. Add songs | Handoff | Pick loaded songs or episodes, then add them there. |
| 144. Search to add | Handoff | Submit a search and copy the selected names to Spotify. |
| 145. Added | Handoff | Check membership there. No automatic receipt of success. |
| 146. Edit details | Handoff | Prepare name and optional description. Save on Spotify. |
| 147. Name missing | Partial | A missing name shows an error. Next leads to instructions. |
| 148. Change cover | Blocked | No file capability or approved image write. |
| 149. Details saved | Handoff | Check the saved fields on Spotify. |
| 150. Edit refused | Handoff | Read Spotify's refusal. No verified rollback here. |
| 151. Make public | Handoff | Review visibility on the site. |
| 152. Now public | Handoff | Check the resulting visibility there. |
| 153. Invite others | Handoff | Use Spotify's invitation controls. |
| 154. Shared playlist | Partial | Rows omit who added each track. |
| 155. People in the playlist | Partial | Collaborators can be filtered. Roles are missing. |
| 156. Change a person | Handoff | Change roles on Spotify. |
| 157. Left out of taste profile | Handoff | Check the list and exclusion state there. |
| 158. Delete | Handoff | Confirm the visit and review deletion on Spotify. |
| 159. Deleted | Blocked | No verified deletion outcome or recovery window. |
| 160. A public playlist | Partial | No reliable save count or inline save. |
| 161. Its menu | Partial | No native copy or report shortcut. |
| 162. Playlist gone | Partial | Retry or visit Spotify. A private list and removal can look alike. |

### Artists

[Details.kt](src/main/java/applet/Details.kt), [Nav.kt](src/main/java/applet/Nav.kt), [Catalog.kt](src/main/java/applet/Catalog.kt), [details.ts](details.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 163. Artist | Partial | No artist pick. Follow requires the site. |
| 164. Following | Handoff | Check follow state on Spotify. |
| 165. Further down | Partial | No dedicated featuring shelf, follower totals or listener cities. |
| 166. All popular songs | Partial | Expand the loaded popular rows in place. |
| 167. Artist menu | Partial | No radio or report shortcut. |
| 168. Artist hidden | Handoff | Use the site when it offers this action. |
| 169. Discography | Partial | Filter labelled releases. No song totals. |
| 170. Albums only | Partial | Requires explicit release types. No song totals. |
| 171. Singles and EPs | Partial | Requires explicit release types. No song totals. |
| 172. Compilations | Partial | Requires explicit release types. No song totals. |
| 173. Discography as grid | Partial | Separate page. Year and kind depend on each card. |
| 174. Sort discography | Partial | Starts in site order and sorts loaded releases only. |
| 175. Fans also like | Partial | See all opens only the loaded artists. |
| 176. Appears on | Partial | See all opens only the loaded releases. |
| 177. About | Partial | No city list, follower count or gallery. |
| 178. Artist's website | Partial | The SDK sheet opens separately without the artist card below it. |
| 179. A new artist | Partial | A generic empty message replaces a special introduction. |

### Albums

[Details.kt](src/main/java/applet/Details.kt), [Album.kt](src/main/java/applet/Album.kt), [AlbumSelection.kt](src/main/java/applet/AlbumSelection.kt), [Catalog.kt](src/main/java/applet/Catalog.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 180. Album | Partial | Missing release date, rights and a separate More by shelf. |
| 181. Playing from it | Partial | No active playback or full release metadata. |
| 182. Album menu | Partial | No queue or radio command. |
| 183. Cover, full size | ✅ Done | Open the artwork. Close or use Back to return. |
| 184. Not out yet | Blocked | No verified upcoming release date. |
| 185. Saved for release day | Blocked | No verified pre-save state or release date. |
| 186. Loading | Partial | Known title and art can appear before tracks arrive. |
| 187. Didn't load | ✅ Done | Retry or open the site. |

### Podcasts and episodes

[ShowScreen.kt](src/main/java/applet/ShowScreen.kt), [Catalog.kt](src/main/java/applet/Catalog.kt), [details.ts](details.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 188. Podcast hub | Partial | Podcasts starts a search. A linked hub can open separately. |
| 189. Show | Partial | No inline episode Save. Follow opens Spotify. |
| 190. Following a show | Handoff | Confirm the follow on Spotify. |
| 191. Sort and filter episodes | Partial | No dedicated Saved or In progress filter. |
| 192. Played hidden | Partial | Depends on loaded progress labels. |
| 193. Search a show | Partial | Search only the loaded episodes. |
| 194. About the show | Partial | Read the description and links. Topics and totals can be absent. |
| 195. Podcast's website | Partial | The SDK sheet opens without the show beneath it. |
| 196. Rate | Handoff | Choose stars and check eligibility on Spotify. |
| 197. Can't rate yet | Blocked | No verified eligibility message. |
| 198. Rating sent | Blocked | No verified rating confirmation. |
| 199. Show menu | Partial | No direct report, notification or hide action. |
| 200. Episode | Partial | Missing remaining time and a similar-episodes section. |
| 201. Transcript | Partial | Search timed lines. Speaker names are missing. |
| 202. No transcript | Partial | An unavailable panel cannot establish permanent absence. |
| 203. Chapters | Partial | Read linked times. No reliable remaining time. |
| 204. Finished episode | Blocked | No verified completion state on the episode page. |
| 205. Episode menu | Partial | Played, save and queue choices depend on Spotify. |
| 206. Saved | Handoff | A generic save may refer to another list. |
| 207. Marked as played | Handoff | Check the resulting played state there. |
| 208. Your Episodes | Partial | No dependable total or time left. Removal opens Spotify. |
| 209. Nothing saved | ✅ Done | The verified empty view offers Find podcasts. |
| 210. New episodes | Partial | Read What's new without day groups or remaining time. |

### Books and authors

[ShowScreen.kt](src/main/java/applet/ShowScreen.kt), [Books.kt](src/main/java/applet/Books.kt), [Catalog.kt](src/main/java/applet/Catalog.kt), [details.ts](details.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 211. Audiobooks | Partial | Starts a search instead of a dedicated hub. |
| 212. A book | Partial | Narrator, length, year, genre and remaining time can be absent. |
| 213. Not in the plan | Partial | A sample points to Spotify's options without proving eligibility. |
| 214. All chapters | Partial | No remaining time on individual rows. |
| 215. Book menu | Partial | No direct sample or finish command. |
| 216. Finished | Blocked | No verified whole-book completion signal. |
| 217. Author | Partial | Linked books without a full biography. |

### Player and lyrics

[NowPlaying.kt](src/main/java/applet/NowPlaying.kt), [Player.kt](src/main/java/applet/Player.kt), [Playing.kt](src/main/java/applet/Playing.kt), [Sound.kt](src/main/java/applet/Sound.kt), [playback.ts](playback.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 218. Player | Partial | The player layout lacks Lyrics and About. Controls are off. |
| 219. Paused, already liked | Partial | A generic save cannot establish a like. |
| 220. Starting | Partial | Start and pause states exist behind the playback switch. |
| 221. Shuffle on | Partial | The layout can represent Shuffle. Entitlement remains unverified. |
| 222. Repeat all | Partial | The layout offers the next repeat mode when enabled. |
| 223. Repeat one | Partial | The layout offers turning repeat off when enabled. |
| 224. Dragging the bar | Partial | The preview follows a drag only with seeking enabled. |
| 225. An ad is playing | Blocked | No verified ad signal across player layouts. |
| 226. Can't play this | Blocked | No failed native start can reach the retry card. |
| 227. Playing somewhere else | Partial | Remote status leads to Spotify without remote controls. |
| 228. About this song | Blocked | No verified song notes panel. |
| 229. Lyrics in time | Blocked | No verified timed lyrics source. |
| 230. Lyrics without timing | Blocked | No verified untimed lyrics source. |
| 231. No lyrics | Blocked | No verified unavailable state. |
| 232. Monthly limit reached | Blocked | No verified quota message. |

### Queue and devices

[QueueScreen.kt](src/main/java/applet/QueueScreen.kt), [Output.kt](src/main/java/applet/Output.kt), [output.ts](output.ts), [collection.ts](collection.ts)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 233. Queue | Blocked | Requires a matching current item and local player. |
| 234. Song in the queue | Blocked | No verified queue occurrence on a matching player. |
| 235. Removed | Blocked | No proven removal result or enabled write. |
| 236. Clear | Blocked | No verified manual group or enabled clear. |
| 237. Only the album left | Blocked | No proof that only source continuation remains. |
| 238. Empty queue | Blocked | Missing rows alone cannot prove an empty queue. |
| 239. Pick a device | Partial | Output guidance opens Spotify. No local device list. |
| 240. No other devices | Blocked | The reader cannot establish the full device list. |
| 241. Playing on a speaker | Partial | Shows output type without the speaker name or volume. |
| 242. Its volume | Blocked | Volume stays on Spotify. |
| 243. Device didn't answer | Partial | Status lacks a named destination or transfer retry. |

### Spoken audio controls

[NowPlaying.kt](src/main/java/applet/NowPlaying.kt), [MainActivity.kt](src/main/java/applet/MainActivity.kt), [ShowScreen.kt](src/main/java/applet/ShowScreen.kt), [Player.kt](src/main/java/applet/Player.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 244. Podcast | Partial | Episode chapters and transcript live on the detail page. |
| 245. Speed | Partial | Fixed speed choices replace a slider. Transport is off. |
| 246. Playing faster | Partial | The speed label needs a live reading. |
| 247. Sleep timer | Partial | A sheet offers choices and cancellation. No active playback. |
| 248. Timer running | Partial | Remaining time needs a running timer. |
| 249. Chapters | Partial | Read chapters on the episode page. |
| 250. Transcript, following along | Blocked | No synchronized transcript highlight. |
| 251. Audiobook | Partial | Missing book duration and chapter count in the player. |

### Profiles

[ListScreen.kt](src/main/java/applet/ListScreen.kt), [SettingsScreen.kt](src/main/java/applet/SettingsScreen.kt), [Menus.kt](src/main/java/applet/Menus.kt), [Drafts.kt](src/main/java/applet/Drafts.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 252. Your profile | Partial | No monthly rankings or complete counts. |
| 253. Your profile menu | Partial | No public preview. |
| 254. Edit profile | Handoff | Prepare a new display name. |
| 255. Photo | Blocked | No file access or approved profile image write. |
| 256. Profile saved | Handoff | Check the new display name there. |
| 257. Top this month | Blocked | No verified monthly artist section. |
| 258. Top songs | Blocked | No verified monthly song section. |
| 259. Public playlists | Partial | Filter loaded rows without follower counts. |
| 260. Followers and following | Partial | Read linked lists. No row-level Follow. |
| 261. Someone's profile | Partial | No complete totals. Follow opens Spotify. |
| 262. Following them | Handoff | Verify the follow there. |
| 263. Their menu | Partial | Block and Report require a site visit. |
| 264. Block | Handoff | Confirm the target on the profile page. |

### Settings

[SettingsScreen.kt](src/main/java/applet/SettingsScreen.kt), [Prefs.kt](src/main/java/applet/Prefs.kt), [Artwork.kt](src/main/java/applet/Artwork.kt), [MainActivity.kt](src/main/java/applet/MainActivity.kt)

| Screen | Status | Current behavior or missing requirement |
| --- | --- | --- |
| 265. Settings | Partial | Account details stay on Spotify. |
| 266. Search settings | Partial | Name and section matches can lead to guidance only. |
| 267. Language | Handoff | Find a language and take the choice to Spotify. |
| 268. Playback | Handoff | Prepare Moving covers. Other options depend on Spotify's app. |
| 269. When interrupted | Blocked | The applet cannot set Spotify's response to calls. |
| 270. Audio quality | Handoff | Prepare streaming quality and normalization. |
| 271. Volume level | Blocked | No verified level control in the current web layout. |
| 272. Equalizer | Blocked | No verified editable bands in the current phone layout. |
| 273. Display | Partial | No screen wake option for lyrics. |
| 274. Text size | ✅ Done | Choose Smaller, System size, Larger or Largest. |
| 275. Social and privacy | Handoff | Review privacy and private session changes on Spotify. |
| 276. Blocked people | Blocked | Privacy and social gives directions. No verified unblock list. |
| 277. Content | Handoff | Prepare the explicit content choice and verify it there. |
| 278. Hidden artists | Blocked | No confirmed list of hidden artists. |
| 279. Notifications | Blocked | No verified per-topic settings for this layout. |
| 280. Allow notifications | Blocked | Background checks with current proof are unavailable. |
| 281. Storage | Partial | Shows covers and recent searches. Lists stay in memory. |
| 282. Clear covers and lists | Partial | Clear covers separately. There is no saved list store. |
| 283. About | Partial | Version and original site only. No update check or report form. |

## Flow inventory

Use the numbered screen rows above for the implementation files, missing steps and handoff conditions. A partial player journey describes the available interface only. Every audible step remains on hold.

### Start and account

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 1.1. Sign in for the first time | Blocked in part | 9, 10, 11, 12, 23 |
| 1.2. Allow protected audio | Blocked in part | 13, 14, 15 |
| 1.3. Look around without an account | Partial | 16, 17 |
| 1.4. Sign in again after the session ends | Partial | 18, 10 |
| 1.5. Start and end a private session | Handoff | 19, 20, 275 |
| 1.6. Check or change the plan | Partial | 19, 21, 265 |
| 1.7. Log out | Partial | 19, 22 |

### Home, history and news

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 2.1. Narrow Home to one kind of listening | Partial | 23, 24, 25, 26, 27 |
| 2.2. Open and play a personal mix | Partial | 28, 29, 218 |
| 2.3. Look back at what you played | Blocked in part | 30, 31, 32, 33, 51 |
| 2.4. See what's new | Partial | 34, 35, 36 |
| 2.5. See what friends play | Blocked | 37, 38 |
| 2.6. Find and follow people | Partial | 39, 83, 262 |

### Song actions and sharing

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 3.1. Save a song to Liked Songs | Handoff | 40, 41 |
| 3.2. Remove a song from Liked Songs | Handoff | 40, 42, 45 |
| 3.3. Add a song to a playlist | Handoff | 40, 42, 43, 44 |
| 3.4. Add to the queue | Blocked | 40, 46 |
| 3.5. Keep a song out of your taste profile | Handoff | 40, 47 |
| 3.6. Start a radio | Blocked | 40, 48 |
| 3.7. Go to a song's artist or album | Partial | 40, 49, 180 |
| 3.8. Read the credits | Handoff | 40, 50 |
| 3.9. Share something | Blocked in part | 51, 52, 53, 54 |
| 3.10. Deal with a song that isn't available | ✅ Done | 60 |

### Search and browse

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 4.1. Browse a genre or mood | Partial | 61, 62 |
| 4.2. Search all of Spotify | Partial | 71, 74, 75 to 88 |
| 4.3. Manage recent searches | Partial | 71, 72, 73 |
| 4.4. Find a concert and tickets | Blocked in part | 63, 64, 65, 66 |
| 4.5. Use another site's page | Blocked in part | 66 to 70 |

### Library journeys

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 5.1. Filter, sort and change the layout | Partial | 89 to 100 |
| 5.2. Search the library | ✅ Done | 101, 102 |
| 5.3. Pin and unpin an item | Blocked in part | 105, 108, 109, 127 |
| 5.4. Save or remove an album, playlist, show or book | Handoff | 105, 106, 107 |
| 5.5. Make a folder | Handoff | 110, 116, 118 |
| 5.6. Organize folders | Blocked in part | 117, 119 to 123 |
| 5.7. Make a playlist | Blocked in part | 110, 111, 112 |
| 5.8. Start a Blend with a friend | Blocked in part | 110, 113 to 115 |
| 5.9. Play and filter Liked Songs | Blocked in part | 124, 125, 126 |
| 5.10. Act on all Liked Songs | Handoff | 127 |
| 5.11. Start a new library | Partial | 103, 104, 110 |
| 5.12. Keep a list readable offline | Blocked | 56, 128 to 130 |

### Playlist journeys

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 6.1. Play a playlist | Partial | 131, 132, 133 |
| 6.2. Add songs from inside a playlist | Handoff | 143, 144, 145 |
| 6.3. Remove one song | Handoff | 138, 139, 142 |
| 6.4. Reorder songs or remove several | Blocked in part | 139, 140, 141, 142. Bulk removal lacks occurrence proof. |
| 6.5. Sort or search inside a playlist | Partial | 134 to 137 |
| 6.6. Edit the name, description or cover | Blocked in part | 146 to 150 |
| 6.7. Make a playlist public | Handoff | 151, 152 |
| 6.8. Invite others to edit | Handoff | 153, 154 |
| 6.9. Manage people in a shared playlist | Handoff | 155, 156 |
| 6.10. Delete a playlist | Blocked in part | 158, 159 |
| 6.11. Leave a playlist out of your taste profile | Handoff | 157 |
| 6.12. Save, copy or report someone else's playlist | Blocked in part | 160, 161, 162. Copy and report lack a verified route. |

### Artists and albums

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 7.1. Follow or unfollow an artist | Handoff | 163, 164 |
| 7.2. Explore an artist | Partial | 163, 165, 166, 175 to 179 |
| 7.3. Browse a discography | Partial | 169 to 174 |
| 7.4. Stop hearing an artist | Blocked in part | 167, 168, 278 |
| 7.5. Report an artist | Blocked | 167. No verified report action. |
| 7.6. Play an album | Partial | 180, 181, 182, 186, 187 |
| 7.7. Save an album for release day | Blocked | 184, 185 |

### Podcasts and audiobooks

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 8.1. Find a podcast | Partial | 188, 189 |
| 8.2. Follow a show and get told about episodes | Blocked in part | 190, 279, 280 |
| 8.3. Sort, filter or search a show's episodes | Partial | 191, 192, 193 |
| 8.4. Rate a show | Blocked in part | 196, 197, 198 |
| 8.5. Learn about a show, hide it or report it | Blocked in part | 194, 195, 199. No verified report route. |
| 8.6. Play or continue an episode | Blocked in part | 200 to 204 |
| 8.7. Save an episode for later | Handoff | 205, 206, 208, 209 |
| 8.8. Mark an episode as played | Handoff | 205, 207 |
| 8.9. Find and listen to an audiobook | Partial | 211 to 215 |
| 8.10. Finish a book or look up its author | Blocked in part | 216, 217 |

### Player, queue and devices

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 9.1. Play and control music | Partial | 218, 219, 220 |
| 9.2. Jump to another moment | Partial | 224 |
| 9.3. Shuffle or repeat | Partial | 221, 222, 223 |
| 9.4. Follow the lyrics | Blocked | 229 to 232 |
| 9.5. Learn about the current song | Blocked | 228 |
| 9.6. Recover a song that won't play | Blocked | 225, 226 |
| 9.7. See and change the queue | Blocked | 233, 234, 235, 238 |
| 9.8. Clear the queue | Blocked | 236, 237 |
| 9.9. Play on another device | Blocked in part | 227, 239 to 243 |
| 9.10. Control a podcast or audiobook | Blocked in part | 244, 249, 250, 251 |
| 9.11. Change the speed | Partial | 245, 246 |
| 9.12. Set a sleep timer | Partial | 247, 248 |

### Profiles and settings

| Flow | Status | Screen rows to check |
| --- | --- | --- |
| 10.1. Edit your profile | Blocked in part | 252 to 256 |
| 10.2. See your top artists and songs | Blocked | 257, 258 |
| 10.3. Follow or unfollow someone | Handoff | 260, 261, 262 |
| 10.4. Block, unblock or report someone | Blocked in part | 263, 264, 276 |
| 10.5. Find a setting | Partial | 265, 266 |
| 10.6. Tune the sound | Blocked in part | 270, 271, 272 |
| 10.7. Choose what others see | Handoff | 275 |
| 10.8. Free up space | Partial | 281, 282 |

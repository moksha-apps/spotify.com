# Android coverage

Problem ID: applet-integration
Problem: Integrate and verify the three Android applets
Spirit animal: 🦦 Otter

See [the website inventory](website-map.md), [plan](plan.md) and [follow-ups](../TODO.md). “Site” means a visible visit. A site capability still needs native work wherever the plan calls for it. Earlier phone observations apply only to the named source builds.

| Journey | Implementation | Samsung evidence and remaining acceptance |
| --- | --- | --- |
| Sign-in and consent | Visible site, isolated profile, HTTPS player opt-in | Source build signed in and showed consent. Recheck continuity on upgrade and dismissal during navigation. |
| Search, category, recovery | Native album results. Route, field and row checks. Explicit site fallback | Earlier album return worked. A second browser reported Playback disabled after visiting the player. Verify rapid edits, no-reload return and retry without losing the term. |
| Releases, artists, tracks | Native album list and filter, artwork and sharing. Track starts in the site. Artist detail remains on site | Short album passed previously. Verify long lists, duplicates, scroll, artwork cancellation and the public share preview without sending. |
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

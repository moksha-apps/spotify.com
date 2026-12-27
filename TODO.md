# Follow-up work

- [x] Confirm Compose, spotify.com at repository root and the first journey in [the plan](docs/plan.md).
- [x] Verify visible sign-in, protected media consent and advancing song and podcast timers on the approved Android phone. See [mobile observations](docs/website-map.md#android-webview-signed-in).
- [ ] Verify sound and distinguish a local player from a Connect mirror. Exercise native controls only with a confirmed local clock. Check interruption, background, headset and lock screen behavior separately.
- [ ] Repeat the five-track mobile album check with a long album and duplicate tracks. Filter focus stayed dismissed after a player visit on 869fb98.
- [ ] Repeat profile switching after sign-in, process death, rotation and switching during an interrupted page load. Prove owner identity before exposing personal library data.
- [ ] The [second search browser](docs/website-map.md#search-after-a-player-visit) showed Playback disabled. Check whether a player visit with no audio and one during playback both allow the no-reload route. Verify scroll restoration, rapid edits, an interrupted load and renderer recovery. The first query, opening an album and returning to results passed.
- [ ] Repeat both paths out of search with the player already running. Player should leave the item and document intact. Open album should warn before replacing the player. Cancel must leave the original playback untouched.
- [ ] Both chooser checks reached Cancel. Inspect the public URL preview for each without sending.
- [ ] Identify a reliable empty search marker. A synthetic query produced approximate matches. Do not translate a timeout into an empty result.
- [ ] The [filtered-album baseline](docs/website-map.md#filter-return-and-frame-baseline) was repeated on 0e31c89. Check first launch and reconnect for blank frames.
- [ ] Investigate the higher frame counts on 0e31c89. Repeat the split measurements after isolating sheet animation and browser drawing. See the [second frame run](docs/website-map.md#album-covers-and-player-visits-on-android-11).
- [ ] Matching results and rejection of a changed category passed on 89a446a. A changed term in Albums was rejected on 6d83956. Check editing during the return read and cancelling before timeout.
- [ ] Scroll quickly through album covers and interrupt a download. Check that cancellation releases a slot, one delayed retry handles transient failure and switching profiles discards the cache. DNS resolution can outlast the socket deadline.

- [ ] Check mobile artist identity and release headings in both an initial and a delayed render. Follow a linked album and verify Back restores the selected artist and original filter. Only six nested album returns are kept.
- [ ] Exercise rapid player searches with late rows. A node first observed after the route changed could pass the old-row check. It inspects up to 30 titled rows.

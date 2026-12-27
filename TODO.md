# Follow-up work

- [x] Confirm Compose, spotify.com at repository root and the first journey in [the plan](docs/plan.md).
- [x] Verify visible sign-in, protected media consent and advancing song and podcast timers on the approved Android phone. See [mobile observations](docs/website-map.md#android-webview-signed-in).
- [ ] Verify sound and distinguish a local player from a Connect mirror. Exercise native controls only with a confirmed local clock. Check interruption, background, headset and lock screen behavior separately.
- [ ] Repeat the five-track mobile album check with a long album and duplicate tracks. Confirm filter focus stays dismissed when returning from the player.
- [ ] Repeat profile switching after sign-in, process death, rotation and switching during an interrupted page load. Prove owner identity before exposing personal library data.
- [ ] Recheck a repeated query and a different query during playback after the intermittent timeout on 869fb98. Verify scroll restoration, rapid edits, an interrupted load and renderer recovery. The first query, opening an album and returning to results passed.
- [ ] Check both paths out of search. Player should leave the item and document intact. Open album should warn before replacing the player. Cancel must leave the original playback untouched.
- [ ] The album chooser opened and was cancelled. Repeat with a track. Confirm the intended public URLs without sending.
- [ ] Identify a reliable empty search marker. A synthetic query produced approximate matches. Do not translate a timeout into an empty result.

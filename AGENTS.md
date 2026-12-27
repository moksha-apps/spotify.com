# Spotify

## Working agreements

- Start with [README](README.md) and [Contributing](CONTRIBUTING.md). Follow the pinned MStack guide when available, otherwise use the matching Moksha checkout’s `mstack/START.md`. Keep site decisions here.
- Confirm the first user journey and toolkit before scaffolding. Ask where the project should live in this existing repository. Keep access limited to the origins and capabilities the journey needs.
- Leave `main` untouched. Normally start a short task branch from `origin/develop` in a separate Git worktree and open a PR into `develop`. Work directly on `develop` only for a small change the maintainer explicitly requests there. Ask before publishing unless the request already covers it. Never force-push.
- Run the smallest relevant check and report what you could not verify. Keep credentials, session data and personal content out of Git. Use synthetic data for writes.
- Add concrete follow-ups to [TODO.md](TODO.md) with enough context to resume and a clear way to tell when each is done. Update existing entries before adding duplicates.

## Independent checkout

Run Git commands from this repository's root. Verify the remote, branch, commit and working tree before editing. Fetch `origin` before publishing and inspect the full outgoing range. Stop on divergence or a rejected push. Confirm the remote SHA after pushing. Leave merges to the maintainer.

This repository contains guidance only. Do not assign a version or tag to the placeholder. Use the first contribution steps in the README. Once the toolkit is chosen, document the manifest path, pinned SDK and CLI, prerequisites and tested check and build commands here. Verify them from a fresh clone outside any platform tree. Use explicit paths for external tools and dependencies.

Use the default Dev APK on an assigned emulator. Select the serial explicitly and pass `--application computer.nirvana.moksha.dev` to applet device commands. Never rely on the default device or run scripts that use untargeted adb commands. Require an explicit request for production operations. Follow MStack safety rules for phone use. Explicit task approval covers subsequent in-place Dev upgrades and reinstalls on the same phone with the same application ID and signer while data and sessions are preserved. Verify these conditions before each update and report the installed build. Ask separately for a new target, fresh install, downgrade, removal or risk to data or sessions. Stop on a signer mismatch. Never uninstall or clear data to fix an upgrade without informed approval.

## First release and upgrades

- Obtain the developer's exact Android `versionName` and positive `versionCode`. Document their source files. Keep package and lockfile versions aligned where applicable. Increase the code above every previously distributed build. Keep the applet ID and production package stable. SDK versions and protocol revisions have separate compatibility requirements.
- Before signing, document and run the toolkit's unsigned release check on clean sources. Only the developer sets up signing, signs locally, handles secrets and publishes. Confirm there is no existing identity before creating a first key. The developer backs it up encrypted and stores passwords separately. Reuse the signer for upgrades.
- Verify the private archive's checksums, source commit, package, version, code and signing certificate. Keep APKs and signing material out of Git. Request a release PR from `develop` to `main` only when authorized.

## After the release merge

1. Run `git fetch origin main` and identify the actual release merge, even if the branch has advanced. Confirm the merge belongs to that history and its Git tree matches the applet revision recorded in the signed archive. Stop on any mismatch.
2. Check `git ls-remote --tags origin` for `v<versionName>` in this repository. Use the released app version. If missing, give the developer the exact annotated tag and single-tag push commands with the verified full merge SHA. Only the developer creates or pushes tags. Never move, delete or reuse a published tag.
3. Verify the remote tag resolves to that SHA. For an annotated tag read the line ending in `^{}`. Report the version, code, merge SHA, tag target and any missing checks. Keep the release open if the tag is missing or points elsewhere. A merge or local tag alone is insufficient.

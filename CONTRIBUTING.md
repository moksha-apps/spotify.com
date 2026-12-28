# Contributing to Spotify

Read the [project instructions](AGENTS.md) and [product specification](SPEC.md) before changing this Kotlin and Compose applet. Keep access limited to the origins and capabilities the journey needs.

## Start a change

Run these commands from the repository root. Replace the example branch and folder with names for your task. A worktree keeps your current checkout and its uncommitted work in place.

```sh
git fetch origin
git worktree add -b docs/local-setup ../spotify.com-local-setup origin/develop
cd ../spotify.com-local-setup
```

Use a short lowercase name such as `feat/search`, `fix/restore-scroll` or `docs/local-setup`. In a paired Moksha workspace, put this worktree in the corresponding applet directory of the other checkout instead. Never copy a working tree or link one checkout into another.

## Check your change

For app changes follow the [Dev build guide](README.md#build-the-default-dev-apk). Verify an ordinary result, a missing result and a signed-out visit. Use a controlled account for any Spotify action that changes data.

For a docs change, check the links and commands you touched. Review `git diff --check` and stage only your own paths. Keep private data, local paths, credentials and generated build outputs out of commits.

## Share the result

Follow the [applet commit guidance](AGENTS.md) for each focused change. Explain the previous behavior, the reason for the change and how it works now in the commit body. When sharing a task branch, open a pull request against `develop`. Describe what changed, how to reproduce it and what you verified. Put deferred work in [TODO.md](TODO.md) with an observable completion condition.

Leave `main` to the maintainers. A direct change on `develop` needs a specific maintainer request and a clean, current checkout. If a push is refused, stop and report it. Never force-push.

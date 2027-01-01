---
name: t3code-fork-sync
description: Update the YosefLm/t3code fork from pingdotgg/t3code on Windows, preserve Android private networking and local Windows behavior, verify the merge, and publish to the fork. Use when asked to sync or update this T3 Code checkout.
---

# Sync the T3 Code fork

Use the main checkout (normally C:/gits/t3code). Read its AGENTS.md. Keep the running Windows server, installed APK, server data, unrelated worktrees and upstream proposal branches intact. Rebuilding or deploying the running products is a separate task.

## Inspect first

Run from the repo root in PowerShell.

```powershell
python .agents/skills/t3code-fork-sync/scripts/inspect_sync.py --fetch
git status -sb
```

The helper checks remote identities, refreshes both main refs, and lists overlapping paths. Omit --fetch for offline inspection. If a fetch fails, resolve it before claiming the fork is current. Confirm main and a clean tree before merging. Preserve local work by using a separate worktree when necessary. Fast-forward to origin/main if behind. Reconcile divergence without rewriting published history. If upstream/main is already an ancestor, skip the merge. Do not create sync-only timestamps or empty commits.

## Integrate with a small diff

Record both starting SHAs. Preview with `git merge-tree --write-tree --name-only HEAD upstream/main`, then use `git merge --no-commit upstream/main`. Inspect unresolved files and automatic merges, including upstream renames. Review `git diff --cached upstream/main` against the previous fork diff. Keep implementation and tests in paths unique to the fork. Use small imports and calls at upstream boundaries. Stage explicit files. Never replace an upstream file wholesale with an older fork version.

- Keep profiles, secret storage, route selection, and Android upload handling in apps/mobile/modules/t3-private-network. Follow the actual request and WebSocket constructors when upstream changes clients. Preserve upstream cancellation, retries, dispatcher limits, pairing and translations. Resolve routes at dial time. OkHttp can connect on another worker.
- Check Expo startup, native library extraction, WebView signed previews, and the existing upload hook. Preserve upstream dependency versions. If a lock conflict concerns only the WebView patch, start from the new upstream lockfile and refresh only that patch hash and its references. Verify a frozen install. Check for other fork lockfile changes first.
- Review changes_since_fork for the Windows terminal opt-in, telemetry and packaging decisions. Update the relevant note only for changed behavior. Keep machine paths, signing keys, credentials, APKs and logs out of commits.

## Verify and publish

Use the repo-pinned Node and pnpm versions. Run pnpm install --frozen-lockfile when dependencies changed. Use psmux for long builds on this machine. Run focused checks for changed boundaries, then `vp run check:changed upstream/main` with NODE_ENV=test. Inspect failures and fix regressions before publishing. For Android networking changes run the following where the native project is available.

```powershell
Push-Location apps/mobile/modules/t3-private-network/engine
go test -mod=readonly -tags=integration ./...
Pop-Location
Push-Location apps/mobile/android
.\gradlew.bat :t3-private-network:testDebugUnitTest :t3-web-socket:testDebugUnitTest :t3-private-network:buildPrivateNetwork -PreactNativeArchitectures=arm64-v8a
Pop-Location
```

Check each exit code. If Gradle names a missing pnpm package path after install, compare apps/mobile/android/build/generated/autolinking/autolinking.json with the current dependency target. Archive only the stale generated JSON outside the repository and retry Gradle. Avoid regenerating a configured Android directory in place. Use a disposable worktree if prebuild is needed. Distinguish local tests from a signed APK or on-device verification.

Check `git diff --cached --check upstream/main`, ensure no unresolved paths, and finish the merge. For a requested fork update push main to origin using a normal push. Respect local-only requests. Verify the upstream SHA is an ancestor, origin/main equals local main, and the worktree status matches expectations. Report the exact revisions and test gaps. Never push to upstream or force-push.

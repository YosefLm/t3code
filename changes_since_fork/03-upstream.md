# Upstream sync history

## First sync

Merge `9ca3c43eb` joined the two local documentation commits with upstream
`01eea2b73`, bringing in 1,415 upstream commits since `9f19d7c66`. This moved
the server from 0.1.17 to 0.1.18. The web client and server were rebuilt together.

## Second sync

Merge `873102aa3` added upstream through `7650dec80`. Two commits changed
release automation and one changed server preview screenshot handling. The
server was rebuilt and restarted. Both local and tailnet endpoints reported
0.1.18. The two Android patches were replayed on top of this base.

## Third sync

Merge `c96f8bad4` updated the upstream base from `7650dec80` to `25ca5b0e3`.
Merge `4ca37cec4` brought that base into main without rewriting the Android
commits. The 95 incoming commits include new Android build plugins for baseline
profiles, edge-to-edge system bars, layout direction and hardware keyboards.
Regenerate the native project and reapply the [local packaging settings](06-local-build.md)
when rebuilding from this revision.

Use `git log --oneline 9f19d7c66..25ca5b0e3` for the upstream history.
Use `git diff 25ca5b0e3 HEAD` to review the fork's own changes.

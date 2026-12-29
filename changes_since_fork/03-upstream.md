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

Use `git log --oneline 9f19d7c66..7650dec80` for the upstream history.
Use `git diff 7650dec80 HEAD` to review the fork's own changes.

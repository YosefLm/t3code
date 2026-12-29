# Windows startup and phone pairing

Commit `a8597daca` added a short setup section to the [root README](../README.md).
It connects the telemetry instructions with unattended startup, a loopback server,
Tailscale Serve and one-time phone pairing. If upstream reorganizes the README,
preserve the setup text or link to these notes.

## Local machine

The Windows task **T3 Code Boot** runs `C:\gits\T3-startup.ps1`, which invokes
`C:\gits\T3-local.ps1`. The latter selects a T3-specific Node 26.15.1 runtime
under the user's local application data, with system Node as a fallback.
These scripts and the task live outside the repository.

The server listens on 127.0.0.1 port 3783. Tailscale Serve forwards tailnet HTTPS
port 9443 to it. Confirm both endpoints return the same serverVersion at
`/.well-known/t3/environment`. Use the launcher's `-Pair` option only when the
phone can reach the server. Never commit its output.

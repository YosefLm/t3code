# Android network profiles

The former single process stopped the current connection when another server was added.
Profiles now bind to the paired host and port. The settings in Add environment support
independent Tailscale sign-ins, WireGuard imports, pause, resume, forget, and explicit
backups. See [setup and overlapping addresses](../apps/mobile/modules/t3-private-network/README.md#connect).

- **Storage**. ProfileStore encrypts saved metadata and WireGuard configurations with an
  Android Keystore key in app-private no-backup storage. Each tsnet process owns its
  node state. The existing Tailscale target reuses its original directory. Enrollment
  keys are not stored in the profile list.
- **Routing**. The native module selects a process for each destination. Separate
  pairing ports distinguish overlapping destinations. A backup is an explicit trust
  decision for the same server. Paused destinations reject requests. The React Native
  fetch and upload helpers now check all saved destinations.
- **Upgrade checks**. Run `go test -tags=integration ./...` in the engine directory and
  `gradlew :t3-private-network:testDebugUnitTest` in apps/mobile/android.
  Verify a cold start, WebSocket reconnect, upload, and signed preview on a phone.
  OkHttp can connect on a different worker than the interceptor. Resolve
  the socket destination independently of the request thread. The router test covers
  both IPv4 literals and MagicDNS-style names on independent workers.

## Reproducing the Android test

Create two single-peer WireGuard test servers with the same tunnel address and
different responses. Import both profiles into Add environment. Set the second
pairing port to 4783 while keeping its tunnel port at 3783. Force-stop T3 and
relaunch it. Check that both profiles return to In use and that each server
receives only the requests for its pairing address. Pause one and retry the other.

The release APK targets ARM64. For a test on an x86_64 emulator the standalone Go
executable must also target Android. A Linux executable can fail when WireGuard
tries to open a netlink route socket that the Android app sandbox restricts.

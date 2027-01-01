# Private networking for T3 on Android

This fork packages tsnet and wireguard-go in one ARM64 executable. Gradle builds it from
`engine` using Go 1.27.4 or newer. No separate VPN app, root access or Android VPN
permission is required. Use a custom native build of T3. Expo Go and upstream store
builds do not include this module.

## Connect

In **Add environment**, scan the T3 QR, tap **Sign in with Tailscale**, and
tap **Pair with T3** after login. For manual setup open **Manage networks**. Enter just the hostname
and port from the pairing URL. Never paste a pairing token into the network fields.

- **Tailscale**. Enter a MagicDNS name and port such as `computer.example.ts.net:9443`.
  Leave the key blank for browser enrollment, or supply a short-lived single-use auth
  key. Approve the new node if required by the tailnet. The node identity stays in
  app-private, non-backed-up storage. Pause stops the engine and retains that
  identity. Revoke it in Tailscale to remove access.
- **WireGuard**. Enter the T3 server's tunnel IPv4 and TCP port. Choose **Import
  WireGuard .conf** or paste a single peer as JSON. The picker reads a file up
  to 16 KiB from Android's document provider at connection time. T3 does not
  upload it or copy it to the app cache. Saved profiles are encrypted with an Android Keystore key.

  A .conf needs one [Interface] with PrivateKey and one IPv4 Address, plus one
  [Peer] with PublicKey, Endpoint and AllowedIPs covering the T3 address. CIDR
  addresses, hostname endpoints, PresharedKey, MTU and PersistentKeepalive are
  supported. Additional IPv6 addresses and DNS entries do not change the
  IPv4-only app route. Multiple peers, hooks, ListenPort and unknown options
  are rejected. The UDP endpoint and the T3 TCP address serve different roles.

  For the JSON format, use the following fields.
  Address is the phone's tunnel IPv4 without a prefix. PrivateKey belongs to the
  phone. PublicKey belongs to the peer. Use base64 WireGuard keys. Endpoint must
  be a numeric IP and UDP port. PresharedKey is optional. The existing peer must
  allow the phone's address and provide a route to the T3 listener. The Windows
  Tailscale Serve endpoint is not a WireGuard peer.

```json
{
  "Address": "10.42.0.2",
  "PrivateKey": "<phone private key>",
  "PublicKey": "<server public key>",
  "Endpoint": "192.0.2.1:51820"
}
```

After the TCP probe succeeds, scan a fresh T3 QR for the same host and port.
T3 authentication and HTTPS certificate validation still apply. Each enabled profile
has a separate process. Each Tailscale login has a separate state directory.
T3 automatically starts saved profiles and retries failed starts or exited engines
every 15 seconds while the app process runs. Pause persists across launches.
Forget deletes the local profile. Revoke Tailscale nodes separately.

The pairing host and port identify an environment. If two separate networks
use the same address, set a distinct pairing port override on the second
profile (for example 4783), then edit the host field after scanning its QR
to use that port. The engine still dials the real port (for example 3783).
For multiple paths to **the same trusted server**, use **Add backup** on an
existing profile, then enter the alternate tunnel destination. The original
pairing hostname must still work for TLS and the HTTP Host header. New requests
use the primary when ready, otherwise a ready backup. Pause a profile to force
the choice. Existing streams do not migrate. A running engine can lose contact
with the server without exiting. Pause it to switch in that case.

## Maintain the fork

Expo autolinks the module. ConnectionsNewRouteScreen mounts the controls and pairing button. The single useLegacyPackaging line in app.config.ts lets Android extract
the executable under nativeLibraryDir. Keep integration changes in their own commit
when rebasing. Rebuild the native app after changing the module or packaging.

The Go provider registry in engine/main.go maps names to dialers. The controls
in PrivateNetwork.android.tsx supply provider-specific fields. The Kotlin bridge
routes React Native OkHttp HTTP and WebSocket requests to the selected endpoint
using a per-launch secret. React Native WebViews and Expo fetch also route signed
T3 asset reads through this connection. External browsers and native file downloads
use their own networking stacks. Keep upstream's makeLiveFetch retry logic intact. The privateFetch import in
liveFetch.ts selects the transport. On Android, T3WebSocket calls withPrivateRoutes()
at dial time in Sockets.kt because its OkHttp client can predate module startup.
Keep these adapters here when upstream changes either client.

Run `go test ./...` in engine. After Expo prebuild, run
`gradlew :t3-private-network:assembleDebug` in apps/mobile/android.
On an ARM64 phone, disable any external VPN, verify enrollment, pair, load threads,
reconnect the WebSocket, then disconnect. Repeat with an existing WireGuard peer.

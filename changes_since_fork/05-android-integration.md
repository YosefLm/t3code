# Three lines of Android integration

Commit `fd1b77ccf` contains the runtime integration outside the module.

1. [app.config.ts](../apps/mobile/app.config.ts) sets `useLegacyPackaging`
   so Android extracts the executable to the app's native library directory.
2. [ConnectionsNewRouteScreen.tsx](../apps/mobile/src/features/connection/ConnectionsNewRouteScreen.tsx)
   imports the module's platform-specific controls.
3. The same screen renders `<PrivateNetwork />` immediately before the QR scanner.
   This lets the user establish a route before scanning a short-lived pairing code.

When upstream moves the scanner, move the import and component to its replacement.
When upstream changes native packaging, verify that the installed ARM64 executable
is available and executable. Expo prebuild regenerates the Android project.

Run the pairing screen test, `go test ./...` in the engine directory and
`gradlew :t3-private-network:assembleDebug` in the generated Android project.
Then inspect the release APK and test HTTP, WebSocket and disconnect on a phone.
To remove the feature, revert the integration first, then remove the module
and regenerate the Android project.

## Static analysis

Metro chooses the Android implementation by filename. Knip resolves the default
fallback instead, so the mobile entry list in the root knip.jsonc explicitly
includes PrivateNetwork.android.tsx. Keep that entry when moving the module.
It affects the unused-file check only.

## QR-assisted Tailscale login

In Add environment, scan the T3 pairing QR first. The Android module reads
only the HTTPS .ts.net hostname and port from the address field. Tap Sign in
with Tailscale, complete browser login if prompted, then tap Pair with T3.
The QR token stays in the T3 form. It is never used as a Tailscale key.
WireGuard or advanced settings opens the .conf importer and manual options.
The upstream screen passes one prop. Other platforms render the empty fallback.

## Restore the last Tailscale route

Android saves only the successful destination next to the private tsnet state.
App startup attempts that route without opening a browser. Disconnect clears
the destination. Switching to WireGuard also clears it on success. WireGuard
profiles and pairing tokens are never written to the route file.

Upstream added an Android WebSocket builder in the sync through 6cb74ac95.
Keep the Gradle dependency and the single socketRoute call in T3WebSocket
together so routing does not replace upstream cancellation or timeouts.

## Pairing over the private route

Expo installs its own global fetch client. It skips the React Native builder,
so a connected tunnel could still time out fetching the T3 descriptor.
The mobile liveFetch adapter selects React Native fetch for the active host
and port only. Other requests keep the usual Expo client. When upgrading
React Native, verify that Libraries/Network/fetch still exports its original
implementation and test the descriptor, token exchange and socket on Android.

Pair with T3 submits the same form as the top-right checkmark when both fields
are present. The user still approves the destination before any token is sent.

The Android socket compares the destination with `this@Route.port`. Inside the
anonymous Socket subclass, an unqualified `port` reads Socket.getPort(), which
is zero before connection. This rejected even the correct private destination.
Check both HTTP and WebSocket connections when changing this guard.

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

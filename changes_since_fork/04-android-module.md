# Embedded Android networking

Commit `d4794532e` keeps the native code, controls, Go dependencies and tests in
[one Expo module](../apps/mobile/modules/t3-private-network/README.md).
The phone can connect to one private T3 endpoint without asking Android to
route other applications through a device-wide VPN.

| Component                                             | Responsibility                                                                                                                                           |
| ----------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `PrivateNetwork.android.tsx` and `PrivateNetwork.tsx` | Show provider controls on Android. Other platforms render nothing.                                                                                       |
| `expo-module.config.json` and `android/build.gradle`  | Register the module and build the ARM64 executable from pinned Go dependencies.                                                                          |
| `PrivateNetworkModule.kt`                             | Start the process, pass the active link and credentials through a pipe, handle browser enrollment and route React Native HTTP and WebSocket connections. |
| `engine/main.go`                                      | Select a provider, probe the server and forward authenticated loopback connections to a fixed target.                                                    |
| `engine/link_android.go`                              | Supply link details from Android when direct network interface enumeration is restricted.                                                                |
| `engine/providers.go`                                 | Implement Tailscale using tsnet and WireGuard using a userspace network stack.                                                                           |
| `engine/main_test.go`                                 | Test a real two-peer WireGuard round trip, bad local credentials and invalid peer configuration.                                                         |

Tailscale enrollment and T3 pairing are separate. The former joins the network.
The latter grants access to the coding server. WireGuard needs an existing,
configured peer. The Windows server still uses the system Tailscale service.

To add a provider, implement the Go dial and cleanup contract, register a name
in the provider map and add the corresponding fields to the Android controls.
Keep endpoint selection in the bridge and provider secrets out of logs.

The module targets ARM64 and React Native's OkHttp hooks. WebViews and other
HTTP stacks can bypass these hooks. Recheck them after a React Native upgrade.
Build success and the Go tests do not prove that a phone can enroll or pair.

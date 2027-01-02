# Changes since the fork

This is the maintenance log for the local T3 Code fork. The starting point was
`pingdotgg/t3code` at `9f19d7c66`. The latest upstream revision covered here is
`25ca5b0e3`.

| Commit                   | Change                                                               | Why it exists                                                                 |
| ------------------------ | -------------------------------------------------------------------- | ----------------------------------------------------------------------------- |
| `60103f5d8`              | [Telemetry guide](01-telemetry.md)                                   | Make the opt-out reproducible and verifiable.                                 |
| `a8597daca`              | [Windows startup and pairing](02-windows.md)                         | Explain how the host becomes reachable before sign-in.                        |
| `9ca3c43eb`              | [First upstream sync](03-upstream.md#first-sync)                     | Bring in upstream through `01eea2b73`.                                        |
| `873102aa3`              | [Second upstream sync](03-upstream.md#second-sync)                   | Include the next three upstream commits through `7650dec80`.                  |
| `d4794532e`              | [Android network module](04-android-module.md)                       | Connect T3 to a private server without a separate phone VPN app.              |
| `fd1b77ccf`              | [Android integration](05-android-integration.md)                     | Mount the controls and package the engine with three lines of upstream edits. |
| `2c9e51e2b`              | [WireGuard .conf import](04-android-module.md#wireguard-file-import) | Read an Android file without pasting the private key into the app.            |
| `c96f8bad4`, `4ca37cec4` | [Third upstream sync](03-upstream.md#third-sync)                     | Bring in 95 changes while retaining the private networking module.            |

This directory adds documentation only. [Local packaging notes](06-local-build.md)
distinguish the installable fork from a stock build. Generated files and machine
settings do not travel with a clone.

## Updating the fork

Start with a clean working tree. Fetch upstream and inspect the incoming commits.
The local branch `fork/upstream-base` contains the fork documentation and upstream
merges before the Android patches. Keep the module and its integration separate.

```sh
git fetch upstream main
git log --oneline fork/upstream-base..upstream/main
git diff --stat fork/upstream-base main
git log --first-parent --oneline upstream/main..main
```

For a published branch, merge upstream into the base branch, then merge the base
into main. For a private patch series, replay the Android and documentation commits
on the updated base. Check the [integration points](05-android-integration.md),
rerun the module tests and build a new APK. Record the new base, any changed
commit IDs and the reason for each new fork patch here. Keep signing keys,
device identities and pairing links outside Git.

## Uploads and Windows terminal sessions

The [transport and terminal notes](07-transport-and-terminal.md) describe
the private upload client and the opt-in Windows ConPTY configuration.

## Android file previews

See [private file previews](08-private-previews.md) for the WebView hook,
the Expo fetch client, and upgrade checks.

## Android network profiles

See [simultaneous network profiles](09-network-profiles.md) for storage, routing and tests.

## Oh My Pi (OMP)

Use T3's existing local ACP provider on the server. Run `omp --version` and
`omp acp --help` in the server account first. Merge this entry into the
existing `providerInstances` object in the server's settings.json. Preserve
other providers and use the full executable path if the server has a different
PATH. In PowerShell, `(Get-Command omp.exe).Source` gives that path.

```json
{
  "omp": {
    "driver": "acpRegistry",
    "displayName": "Oh My Pi (OMP)",
    "enabled": true,
    "config": {
      "source": "local",
      "commandPath": "omp",
      "commandArgs": ["acp"]
    }
  }
}
```

Select **Oh My Pi (OMP)** in a new thread on that environment. Model credentials
stay with OMP on the server. The phone needs no OMP installation. Recheck the
ACP handshake and model list after upgrading OMP.

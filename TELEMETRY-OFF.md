# Turn off T3 Code telemetry

For a quick opt-out, open **Settings → General → Privacy & telemetry** and choose **Off**.

## Start the server with telemetry disabled

Stop the existing server first. From the root of a built checkout, run the following in PowerShell.

```powershell
$env:DO_NOT_TRACK = '1'
$env:T3CODE_TELEMETRY_TIER = 'off'
$env:T3CODE_TELEMETRY_ENABLED = 'false'
$env:T3CODE_OTEL_SDK_DISABLED = 'true'
$env:OTEL_SDK_DISABLED = 'true'
node .\apps\server\dist\bin.mjs serve --host 127.0.0.1
```

These variables apply to this shell and its child processes. To keep them in effect after a restart, put the five assignments in your launcher before the server command. Keep your existing network and pairing options.

## Verify the running server

Check that **Privacy & telemetry** shows **Off**. The startup log should also report that `T3CODE_OTEL_SDK_DISABLED` is set and no telemetry is exported. A managed policy can override the usage telemetry setting.

## Phone access

The web client uses the server setting. In the native mobile app, also open **Settings → About T3 Code → Diagnostics** and turn off **Send crash reports** and **Send connection traces**.

Third-party coding agents have their own privacy settings. See [T3 Code product usage data](docs/user/telemetry.md) for details.

# Android upload transport and Windows terminal sessions

## Uploads

Expo File.upload creates its own Android HTTP client. It bypasses the private
network builder even when pairing and WebSocket traffic work. Metro selects
transport.android.ts. On a matching active host and port, the app now sends a
binary URI body with React Native XMLHttpRequest. Android streams the file
without converting it to base64 in JS. The existing upload code retains the
progress callback, cancellation signal, permission check and retry policy.
Other origins and platforms keep Expo uploads. Keep the Metro entry in Knip.

For device verification, send a file to a thread over an embedded private
route. Check that one upload URL suffices and the server receives the bytes.
Cancel a second transfer and verify the outbox recovers. The signed upload
URL is sensitive and must stay out of logs.

## Windows terminals

The local server stopped when a terminal was attached in its noninteractive
Windows scheduled session. The same request worked in an interactive session.
Set T3_WINDOWS_CONPTY_DLL=1 in the server environment to select node-pty's
bundled ConPTY implementation on Windows. Without the flag the upstream
default remains in effect. Verify the conpty.dll and OpenConsole.exe files
are present in the installed node-pty prebuild before enabling it.

On this Windows host the local startup launcher monitors the child process,
logs start and exit times, and retries unexpected exits. It waits for the
previous process to release the listener before starting a replacement.
The launcher and signed APK are machine-specific and stay outside Git.
Verify terminal.attach, terminal.write, terminal output and terminal.close
over the authenticated WebSocket, then confirm the server PID is unchanged.

The DLL alone did not stop the exit in Session 0. The successful live test
used the signed-in desktop session. The boot launcher and desktop launcher
coordinate through an exclusive per-user file handle. At login the boot
launcher releases its own child so the desktop launcher can take over.
Expect a brief reconnect during that handoff. Verify after a full reboot.

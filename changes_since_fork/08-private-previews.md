# Private file previews on Android

T3 signs a URL over its WebSocket, then the viewer reads the document over
HTTP. Android WebView and Expo fetch use separate HTTP clients. Without the
private route, signing can succeed while the subsequent read fails.

The existing react-native-webview patch exposes an optional request callback.
The Android network module installs it while a route is active and removes
it on disconnect. Expo fetch checks the current route for each request.
PrivateAssets limits interception to GET and HEAD under /api/assets/ on the
selected host and port. The server still validates the signed URL. WebView
keeps the original origin and receives the response stream, MIME type, status
and security headers. Redirects are disabled. Other sites use normal networking.
Native download managers and external browsers remain separate.

When upgrading react-native-webview, retain the callback in RNCWebViewClient
and update the pnpm patch hash. Test an HTML file with relative CSS and an
image, an inline HTML attachment, source view and ZIP preview. Confirm other
origins and unauthorized requests remain outside the private route.

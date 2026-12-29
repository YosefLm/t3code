# Local Android packaging

The personal build uses the name **T3 Private** and the Android application ID
`com.t3tools.t3code.yosef`. This allows a separate installation alongside T3 Code
from the Play Store. Android keeps the two apps' data and permissions separate.

These changes apply to the generated project under `apps/mobile/android` only.
They are outside the two Android source patches. Reapply them after regenerating
the Android project.

1. Generate the Android project with Expo prebuild. Set the app module's
   `applicationId` to the ID above and keep its original Kotlin namespace.
2. Set the generated `app_name` string to T3 Private. Disable the
   `expo.modules.updates.ENABLED` manifest flag so a stock over-the-air update
   cannot replace the JavaScript that loads the fork's native controls.
3. Use the repository's Node version, JDK 21, the Android SDK and Go 1.27.4 or
   newer. In the generated Android project run
   `gradlew :app:assembleRelease -PreactNativeArchitectures=arm64-v8a`.
4. Sign with the same private Android signing key on each update. Verify the APK
   with `apksigner verify`. Check the application ID and the entry
   `lib/arm64-v8a/libt3network.so` before installing.
5. On an authorized phone use `adb install -r` with the signed APK. If signatures
   differ, identify the original key before proceeding. Uninstalling deletes app data.

The Android library archive is a build dependency. Only the signed application
APK is installable. Keep APKs, credentials and local signing material outside Git.

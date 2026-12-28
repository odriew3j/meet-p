# Meet-P for Android

Native Android client for the Meet-P server, made for a Computer Networks course.

```mermaid
flowchart LR
  UI[Compose UI] --> VM[MeetingViewModel] --> R[MeetingReducer]
  VM --> M[media: audio, camera, screen]
  VM --> T[OkHttpMeetingTransport]
  T <-->|one WebSocket: JSON + binary| S[Meet-P server]
  S <--> B[Browser / other phones]
```

## Build
Needs JDK 17 or newer and Android SDK 36.

```
gradlew testDebugUnitTest lintDebug assembleDebug
```

If Google/Maven repositories are unreachable, add `--init-script mirror.init.gradle.kts`.

## LAN and tunnel testing
- Debug builds allow `ws://<computer-ip>:8765` and user-installed CAs (for mkcert).
- Release builds accept only `wss://` with a system-trusted certificate, for example through a tunnel or a reverse proxy.

## Release signing
Create the key once and back it up. Losing it means you cannot update the app.

```
keytool -genkeypair -v -keystore meetp.jks -alias meetp -keyalg RSA -keysize 2048 -validity 10000
```

`keystore.properties` (git-ignored, next to this file):

```
storeFile=C:/keys/meetp.jks
storePassword=...
keyAlias=meetp
keyPassword=...
```

Then `gradlew assembleRelease bundleRelease`. Outputs are in `app/build/outputs/apk/release` and `app/build/outputs/bundle/release`. Without the key the outputs are unsigned.

Version numbers are `appVersionCode` and `appVersionName` in `gradle/libs.versions.toml`. Raise the code for every upload.

## Publishing
1. Use the same key for Google Play, Cafe Bazaar and Myket. In Play App Signing, enroll this same key so users can update across stores.
2. Upload the AAB to Play and the signed APK to Bazaar and Myket.
3. Host `docs/privacy.html` at the URL in `app/build.gradle.kts` and make sure the support email works.
4. Fill the store forms using `store/listing.md`.

## 16 KB page size
Check native libraries in the release APK with `zipalign -c -P 16 -v 4 app-release.apk` (Build-Tools 35 or newer).

## Known limits
JPEG video over TCP uses much bandwidth, and one lost packet delays everything behind it (head-of-line blocking). Encryption ends at the server; it is not end-to-end.

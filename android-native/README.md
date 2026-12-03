# BunnySnipes for Android

The Android edition is a native Java/Canvas game, not a WebView wrapper. It shares the game concept and rules with the browser edition, but has its own renderer, input handling, score storage, and multiplayer transports.

The main project README describes the modes and current game rules: [`../README.md`](../README.md).

## Requirements and build

- JDK 17
- Android SDK installed and configured for the project
- Android Gradle Plugin and Gradle wrapper versions declared in this directory

Build a debug APK from this directory:

```powershell
.\gradlew.bat :app:assembleDebug
```

On macOS or Linux, use `./gradlew :app:assembleDebug`. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Debug builds are for testing; sign a release build with the intended release key before distributing it.

The app supports Android 8.0 (API 26) and later. Nearby play depends on Google Play services and Android nearby-device permissions. Use two physical Android devices for a realistic connectivity test.

## In-app Android updates

The home screen and single-player game HUD have a **Check for Updates** button. It checks the latest stable release from `Blacklisted-Binary/BunnySnipes`, downloads its `BunnySnipes-Android.apk` asset over HTTPS, and verifies the APK's package name, that its `versionCode` is newer, and that its signing certificate matches the installed app. Downloads are limited to 100 MiB and are staged in the app's private cache.

To publish an update:

1. Build a release APK with the **same signing key** as the app already installed on players' devices. The repository does not contain a production signing key; never commit one.
2. Increase `versionCode` in `app/build.gradle` and set an appropriate `versionName`.
3. Create a non-draft, non-prerelease GitHub Release and attach the APK with the exact asset name `BunnySnipes-Android.apk`.

The updater intentionally reports that no stable release is available until one exists. It will reject a different package, an APK with a non-increasing version code, an oversized or incomplete download, or a signing-certificate mismatch. A debug APK can update only an installation signed with the same debug key; it cannot replace a production-signed install.

Android remains in control of installation. On Android 8.0 and later, the user may first need to allow installs from BunnySnipes in system settings, then confirm the update in Android's package installer. The app cannot bypass these confirmations or install silently.

## Play options

- **Solo:** Campaign, 90-second Score Attack, and Endurance.
- **Same device:** Hotseat and split-screen play.
- **Nearby:** Host or discover a nearby room through Google Nearby Connections. It negotiates supported peer-to-peer transports such as Wi-Fi or Bluetooth; it is intended for devices in the same vicinity and may require connectivity or services provided by Google Play.
- **Online:** Create or join a two-player room through the Cloudflare Durable Objects WebSocket relay in `online/`.

Nearby and Online are separate transports. The room relay is not required for solo, hotseat, split-screen, or nearby play.

## Online room relay

The Worker in `online/` is a two-player WebSocket relay. Player 1 hosts and sends game-state updates to player 2. The service validates message shapes and size bounds, but it does not run an authoritative game simulation, create user accounts, provide matchmaking, or save scores.

Run the protocol tests:

```sh
npm install
npm test
```

To deploy the Worker, configure the Cloudflare account and Durable Objects namespace for the project, authenticate Wrangler, and run:

```sh
npx wrangler login
npm run deploy
```

Set the Android app's online WebSocket base URL to the deployed secure endpoint when building:

```powershell
.\gradlew.bat -PbunnysnipesOnlineWsUrl=wss://your-room-host.example :app:assembleDebug
```

The app appends `/room/{code}` to the configured base URL. Room codes should be shared only with the intended opponent. A deployed relay endpoint alone does not make the game cheat-proof or private.

## Scores and configuration

Android stores local scores on the device. It can optionally read and submit shared Supabase scores for Campaign, Score Attack, and Endurance when the player chooses to save at the end of a run. Hotseat and split-screen scores remain local.

1. Run the repository's [`../supabase/schema.sql`](../supabase/schema.sql) in the intended Supabase project.
2. Add the project URL and **public anon/publishable key** to the ignored `local.properties` file in this directory:

   ```properties
   bunnysnipesSupabaseUrl=https\://YOUR_PROJECT.supabase.co
   bunnysnipesSupabaseAnonKey=YOUR_PUBLIC_ANON_OR_PUBLISHABLE_KEY
   ```

3. Build normally with the Gradle wrapper.

These are public client settings and are compiled into the app. Never use a `service_role`, `sb_secret_`, database password, or other server secret in the client. The build rejects the secret-key prefix. Public anonymous score submissions can be forged or spammed; the leaderboard is suitable for casual play, not a prize or competitive result.

`local.properties`, signing keys, generated APKs, and build output are excluded from the public source tree. Do not commit credentials or release keystores.

## Audio

The app offers the album game clip, a classic MIDI-derived soundtrack, or alternating playback. On a fresh install, the default is **alternate both tracks with a 20-second quiet gap**. Saved player settings are preserved. The MIDI source can be exported from the soundtrack settings.

## Implementation map

```text
app/src/main/java/     Game engine, Canvas view, activities, audio and network code
app/src/main/res/      App resources and packaged soundtrack audio
online/                Cloudflare Worker and room protocol tests
gradle/                Gradle wrapper configuration
```

The browser version remains independently playable from the repository root. Android multiplayer features are not available in the browser edition.

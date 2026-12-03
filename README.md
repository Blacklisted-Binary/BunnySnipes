# BunnySnipes

<p align="center"><strong>A cigarette-filter arcade game from Blacklisted Binary Labs</strong></p>
<p align="center"><em>Dark comedy. Questionable bunny. Surprisingly responsible code.</em></p>

**BunnySnipes** is a fast, cigarette-themed arcade game built around one tiny filter, a growing paper trail, and a timer with no sympathy. Collect rolling-tobacco pouches, chase Bunny Bills, dodge your own increasingly bad decisions, and see how much score you can bank before the ashtray wins.

It is a Blacklisted Binary Labs project: darkly comic by design, engineered with rather more care than the bunny's lifestyle deserves. The game is stylized fiction, not smoking advice or a nicotine product.

## Play on the web

The browser game is a single-page HTML5 Canvas app. No server, package manager, framework, or build step is needed for local play.

1. Download or clone this repository.
2. Open `index.html` in a modern browser, or serve the repository root with any static file host.
3. Use **WASD** or the **arrow keys** to steer. **Space** pauses or resumes. On touch devices, use the on-screen arrows or swipe on the playfield.

The web edition needs a browser with JavaScript and HTML5 Canvas; browser audio support is needed for the soundtrack. It does **not** require Java or a Java browser plug-in. Host the whole repository (including `assets/`) to keep the soundtrack and downloadable MIDI available. Local browser scores work without a network connection; cloud scores require the optional Supabase setup below.

## Game modes

| Mode | What happens |
| --- | --- |
| **Campaign** | Start each level as a filter and collect a randomly chosen 5–15 tobacco-pouch target to roll the cigarette and advance. Speed rises with progress; the regular cigarette timer starts at 5:00. |
| **Score Attack** | One 90-second run with no collection target. Gather as many pouches and Bunny Bills as possible. The run ends when the timer expires or all tube lives are lost. Pouches contain white tobacco in this mode. |
| **Endurance** | An endless climb that starts with five tube lives. Pouch targets and movement speed rise as the run progresses, and the level timer tightens with level milestones. |
| **Level Workshop** | Place or erase up to 80 obstacles, test a custom route, and share a compact challenge link. Workshop maps are local/browser data; the editor is not a multiplayer service. |

### Campaign, timers, and lives

- Each new run starts with five tube lives. Losing a life resets the roller, not the whole run.
- A completed level rewards one tube life. Collecting a Bunny Bill rewards up to two, subject to the 20-tube cap.
- At a full pack, another Bunny Bill triggers temporary invincibility rather than a 21st life. The next tobacco pouch ends that bonus and counts twice for score and body growth.
- Regular levels begin at **5:00**. After level 10, the timer drops by one minute every ten levels until it reaches **2:30**, where it stays.
- Every fifth Campaign and Endurance level is a timed pouch round. The round duration is selected between **0:45 and 2:50**; longer rounds are more likely earlier in the run and shorter rounds become more likely at higher levels. The pouches stay pouches, but their tobacco is white. There is no pouch quota: collect as many as possible before time expires or the lives run out.
- Surviving a timed pouch round grants its completion bonus. Losing all lives still ends the run.
- The game shows the score and remaining tube lives throughout play. The final screen reports the Score Attack pouch and Bunny Bill haul.

### Soundtrack

The game includes the album-release game clip and a classic video-game-style MIDI arrangement. Settings include volume, track selection, and a quiet interval between plays. **The default alternates album and MIDI, with a 20-second quiet gap.** The album game clip is trimmed for looping and fades out over its final four seconds. The MIDI file can be downloaded from the browser game or exported from Android.

## Native Android edition

`android-native/` contains a separate native Java/Canvas app. It is not a WebView wrapper and does not require the browser edition to run.

- Campaign, Score Attack, and Endurance.
- Same-device hotseat and split-screen play.
- Nearby two-device play using Google Nearby Connections and supported peer-to-peer transports.
- Online two-player rooms through the optional Cloudflare Durable Objects WebSocket relay in `android-native/online/`.
- Local scoreboards, plus optional shared Supabase scores for Campaign, Score Attack, and Endurance.
- Touch controls, animated game art, tube-life display, level timers, and soundtrack settings.
- An in-app GitHub Release checker and verified APK handoff to Android's package installer.

The Android multiplayer choices are separate engines: Nearby Connections is for players physically near one another; the online room relay connects players over the internet. Online rooms require the Worker to be deployed and an appropriate secure WebSocket URL to be configured. Nearby play requires Google Play services and the relevant Android permissions. Test nearby connectivity on two physical devices.

The Android home screen and in-game HUD include **Check for Updates**. It checks the latest stable GitHub Release, downloads the fixed APK asset, and verifies the app package, increasing version code, and signing certificate before handing it to Android. The player still approves the install in Android; the app does not silently install updates. A compatible signed release must be published before the updater can find one.

See [`android-native/README.md`](android-native/README.md) for build, update-release requirements, multiplayer, and score configuration details.

## Leaderboards and trust boundaries

The browser stores local scores in that browser when Supabase is not configured. With Supabase configured, the browser can read and submit public scores. Android keeps local scores on-device and can optionally use the same Supabase tables for the three solo modes; hotseat and split-screen results stay local.

These are **casual leaderboards, not verified competition**. A public client can be modified and a score can be submitted directly; the current setup does not prove that a run was earned. Do not use these client-submitted scores to decide a contest, award money, or determine eligibility for a prize. A competitive leaderboard would need server-side run validation, rate limiting, and an appropriate identity/abuse model.

### Promotional-game note

BunnySnipes has been discussed as a discoverable bonus game for official Bunny Bill's / Blacklisted Binary Records pages. The game repository does not validate raffle entries, award Bitcoin, or establish giveaway rules. Any real promotion must be announced and administered separately through official channels with its own published terms; playing this source build is not proof of eligibility or an entry.

## Build and configure

### Browser

There is no browser build command. Open `index.html` directly or deploy the repository as static files. Keep `index.html` and `assets/` together.

For optional Supabase scores:

1. Create or choose the intended Supabase project.
2. Run [`supabase/schema.sql`](supabase/schema.sql) in the SQL editor.
3. Set `SUPABASE_URL` and `SUPABASE_ANON_KEY` in `index.html` to the project URL and its public anon/publishable key.
4. Deploy over HTTPS and test in a second browser.

Only a public anon/publishable key belongs in browser code. Never put a `service_role`, `sb_secret_`, database password, or other server secret in this repository. Row-level security constrains access; it does not make client-submitted scores trustworthy.

### Android

Use JDK 17 and an Android SDK installation supported by the project. From `android-native/`, build a debug APK with:

```powershell
.\gradlew.bat :app:assembleDebug
```

The output is `app/build/outputs/apk/debug/app-debug.apk`. The local SDK path and optional Supabase configuration belong in the ignored `android-native/local.properties`, not in a commit. See the Android README for the required public configuration keys and the online-room URL override.

### Online room relay

The Cloudflare Worker source and protocol tests are in `android-native/online/`. From that directory:

```sh
npm install
npm test
npx wrangler login
npm run deploy
```

The relay uses Durable Objects, accepts two players per room, and forwards bounded game-state messages. It is a transport service, not an account system, matchmaking platform, leaderboard, anti-cheat service, or score authority. Configure the Android app to use the deployed `wss://` endpoint before distributing an online-ready build.

## Repository map

```text
index.html                         Browser game, UI, and Canvas renderer
assets/                            Game soundtrack and MIDI download
android-native/app/                Native Android application
android-native/online/             Cloudflare room relay and protocol tests
supabase/schema.sql                Optional shared-score schema and policies
```

Generated APKs, Gradle build output, local SDK settings, handoff archives, and the original full-length audio source are intentionally not part of the public source tree.

## Roadmap

These are candidate improvements, not release promises or dates:

1. **Keep the web and Android rules in lockstep.** Expand repeatable tests around timers, life rewards, bonus rounds, and Score Attack so a fix in one client does not leave the other telling a different story.
2. **Make multiplayer more resilient.** Improve room discovery and status, handle disconnects and reconnects cleanly, and test the online relay under slow or interrupted networks.
3. **Build a trustworthy competition path.** Add a server-validated score submission flow before using leaderboards for tournaments, giveaways, or prizes.
4. **Publish a production Android release.** Create stable signed releases with the required APK asset, monotonically increasing version codes, and the same signing key used for existing installations; test the in-app installer flow on supported Android versions.
5. **Broaden accessibility and device support.** Continue testing touch layouts, keyboard operation, reduced-motion behavior, readable status updates, and smaller screens.
6. **Explore official-site bonus-game integration.** If the game is embedded or hidden as a music-page Easter egg, keep the promotion rules, eligibility, and any prize-entry verification outside the untrusted game client.

## Contributing and reuse

Issues and pull requests are welcome. Keep the two multiplayer transports and the casual-score trust boundaries explicit when proposing changes; a cheeky bunny is not a security review.

This repository currently has no `LICENSE` file. Public visibility does not grant permission to redistribute or reuse the code, art, or music. Ask the project owner before reusing them.

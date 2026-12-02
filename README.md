# TransitTracker

Personal NSW public transport app (Android first, iOS later) built on Transport for NSW open data.
See [docs/transittracker-backend-plan.md](docs/transittracker-backend-plan.md) for the backend design
and [docs/transittracker-frontend-plan.md](docs/transittracker-frontend-plan.md) for the UI plan.

## Modules

| Module | What it is |
|---|---|
| `shared:model` | Contracts: domain types, HTTP API payloads, `TransitCore` (front-end contract), `Timetable` interface, `ServiceTime` (the only GTFS time maths) |
| `shared:timetable` | Timetable pack schema (SQLDelight), pack reader implementing `Timetable` |
| `shared:core` | `TransitCore` implementation for phones: API client, polling, live overlay, pack updater, fake |
| `server:spi` | Server-internal interfaces (`LiveData`, `TimetableRepository`, `WatchService`, ...) and `ServerConfig` |
| `server:pipeline` | Nightly GTFS fetch/validate and timetable pack builder |
| `server:live` | Fetch-on-demand GTFS-Realtime cache, decoding and matching |
| `server:watch` | Push watch engine and FCM sender |
| `server:app` | Ktor HTTP API, SQLite state, sign-in checks and allow list (invite codes as a fallback), `tt-admin`, wiring |

Shared modules are Kotlin Multiplatform: a JVM target always, Android targets when an Android SDK is present (`-Ptt.android=false` turns them off), and iOS targets (`iosArm64`, `iosSimulatorArm64`) on a Mac with Xcode (`-Ptt.ios=false` turns them off). Linux builds, including the server image, never see the iOS targets. The iOS port is planned in [docs/ios-port-plan.md](docs/ios-port-plan.md).

## Build

```bash
./gradlew build
```

Requires JDK 21. On a Mac, the iOS side builds and tests with:

```bash
./gradlew :app:ui:linkDebugFrameworkIosSimulatorArm64
```

```bash
./gradlew iosSimulatorArm64Test
```

(the first iOS build downloads Kotlin/Native's toolchain and the zstd 1.5.7 source release, checked against its SHA-256). The iPhone app's Xcode project is in [iosApp/](iosApp/README.md): its `Demo` scheme runs the app on fake data in the simulator.

Secrets (TfNSW API key, Firebase service account) are read from the environment on the server only; never commit them.

## Accounts

The app signs in with Google (Firebase Authentication, project `transittracker-633f552b`) and
uses `https://tt.finnjones.me` unless a build names another server. tt-server checks each
sign-in and lets in the accounts on its allow list (`tt-admin allow <email>`). Each user's saved
trips, places, display settings and recent searches are also kept in Cloud Firestore, so they
come back on a new phone. Setup: [androidApp/README.md](androidApp/README.md) ("Sign-in and saved
data"), [deploy/README.md](deploy/README.md) (step 5 and 10) and [firebase/](firebase/).

## Run it locally

No TfNSW key or Firebase project needed: import the synthetic fixture as the `syd-rail` pack,
create an invite and start the server (push messages are only logged without Firebase, and
without `FIREBASE_PROJECT_ID` sign-in is off, so invite codes are the way in).

```bash
./gradlew :server:app:installDist
export TT_DATA_DIR=$PWD/data TT_PORT=8080          # data/ is git-ignored
bin=server/app/build/install/tt-server/bin
$bin/tt-admin import-gtfs syd-rail testdata/gtfs/mini-rail   # a GTFS zip works too
$bin/tt-admin invite                                         # prints a one-time code
$bin/tt-server &                                             # Ctrl-C / kill to stop

curl localhost:8080/health
# {"ok":true,"timetableLoaded":true,"timetableVersion":"..."}
curl -X POST -H 'Content-Type: application/json' -d '{"inviteCode":"<code>"}' localhost:8080/v1/join
curl -H 'Authorization: Bearer <deviceToken>' localhost:8080/v1/config
```

Live data stays empty without `TFNSW_API_KEY`. To try it offline, point `TT_REPLAY_DIR` at
GTFS-Realtime files named `<feed>-<kind>.pb` (e.g. `sydneytrains-tripupdates.pb`) or at a copy
of a server's `data/recordings`; they are served instead of calling TfNSW. All settings are in
[deploy/.env.example](deploy/.env.example); `server/app/src/test/.../EndToEndTest.kt` runs the
whole system (pipeline, live, watch engine, API and the phone engine) against the fixture.

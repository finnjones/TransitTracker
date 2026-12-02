# TransitTracker on iOS: port plan

Status: **Draft v1** · Goal: the same app, built natively for iPhone (Kotlin/Native plus
Compose Multiplatform), installed through TestFlight and later the App Store.

The front-end plan already chose Compose Multiplatform so that "iOS later becomes a thin shell"
(frontend plan F4). The repository is close to ready: the screens and design system are in
`app/ui/src/commonMain` (about 29k lines, no `java.*`), fonts and sprites are Compose resources,
and every platform job goes through an interface (`PlatformServices`, `AccountService`,
`KeyValueStore`, `FileStore`, `TimetableOpener`, `Decompressor`, `NetworkStatus`). This port
adds an iOS target, iOS versions of those interfaces and an Xcode shell. Screens are not
rewritten.

## 1. What has to be built

| Area | Android today | iOS |
|---|---|---|
| Targets | `jvm()` + Android when an SDK is present | Add `iosArm64()` and `iosSimulatorArm64()` to `shared:model`, `shared:timetable`, `shared:core`, `app:ui`, only on a macOS host (a `tt.ios` flag set in `settings.gradle.kts`, like `tt.android`), so the Linux server image and Docker build don't change |
| HTTP | OkHttp engine | Ktor Darwin engine (`ktor-client-darwin`) |
| Timetable packs | Read-only framework-SQLite driver | SQLDelight `native-driver`, opened read-only (match `ReadOnlySqliteDriver`: packs are never written) |
| Pack decompression | zstd-jni | **Decision D1** below |
| Key-value store | Properties file, split backed-up / not backed-up | Files under Application Support; the device token, push token, caches and packs are marked "exclude from backup" (`NSURLIsExcludedFromBackupKey`) to match Android's `noBackupFilesDir` |
| File store | Temp file + atomic rename | `NSFileManager` with `replaceItemAtURL` |
| Network status | `ConnectivityManager` | `NWPathMonitor` (`isExpensive` / `isConstrained` mean metered) |
| `Caches` (`expect`/`actual`) | Android actual | iOS actual |
| Location | Fused location | `CLLocationManager`, "When In Use" only |
| Notifications permission | Android 13 runtime permission | `UNUserNotificationCenter.requestAuthorization` |
| Reduce motion, battery saver | System settings | `UIAccessibility.isReduceMotionEnabled`, `NSProcessInfo.isLowPowerModeEnabled` (with their change notifications) |
| Open URL, version | Intents, `PackageInfo` | `UIApplication.openURL`, `CFBundleShortVersionString` + `CFBundleVersion` |
| In-app updates | GitHub release APKs (`AppUpdater`) | None: `updater = null`. TestFlight and the App Store do this |
| Sign-in and saved data | Credential Manager + Firebase Auth, Firestore | Firebase iOS SDK (Swift Package Manager) with Google Sign-In; written in Swift and handed to Kotlin as an `AccountService` and a cloud key-value store |
| Push | FCM service | APNs through FCM (`FirebaseMessaging` on iOS); register with `platform = "ios"` (the API field already exists and defaults to `"android"`) |
| Back | System back + on-screen chevron | On-screen chevron (already on every page header) plus an edge-swipe back gesture |
| Shell | `MainActivity`, `TransitTrackerApplication` | `/iosApp`: a SwiftUI app hosting `ComposeUIViewController`, `AppDelegate` for push |

The server needs no change to work. One optional change: `FcmPushSender` sends a top-level
`notification` block, which iOS shows, but only an `android` block for priority, channel and
tag. Adding an `apns` block (`apns-priority`, `apns-collapse-id` from the same tag,
`interruption-level: time-sensitive` for delays and cancellations) makes iPhone alerts behave
like Android ones.

## 2. Decisions to make

| # | Question | Recommendation |
|---|---|---|
| D1 | zstd on iOS (zstd-jni is JVM only; iOS has no public zstd) | Kotlin/Native `cinterop` against the official zstd C library's decompressor, built from a pinned release in the Gradle build. Alternative: have the server also offer packs as zlib/LZFSE, which iOS decompresses natively, at the cost of a server change and larger downloads. **Decided: cinterop** (phase 1: `shared/core` builds zstd 1.5.7's decompressor from the checksummed release) |
| D2 | Key-value store | Plain files under Application Support, same format as Android, rather than `NSUserDefaults`, so the backed-up / not-backed-up split carries over exactly. Phase 1: plain files and the same split, with each file a JSON object rather than Java's `.properties` format (no shared files cross platforms, and Kotlin/Native has no `Properties`) |
| D3 | Sign in with Apple | Not needed for TestFlight. **Required for the App Store** while Google sign-in is offered (App Review guideline 4.8). Add it in phase 6 if the app goes public |
| D4 | Minimum iOS | iOS 17 (covers almost every iPhone in use; Compose Multiplatform supports older, but there's no reason to test them). **Decided: iOS 17** |
| D5 | Bundle id | `app.transittracker` to match the Android package, unless taken. **Decided: `app.transittracker`** |

## 3. Things only a person can do

Do these before the phase that needs them. Claude can't do them.

1. **A Mac with Xcode** (current release, with the iOS platform installed), JDK 21, and Claude
   Code on the Mac (the desktop app is best: it has an iOS Simulator pane). Cloud sessions run on
   Linux and cannot build or run iOS apps. Needed from phase 1.
2. **Apple Developer Program** membership (US$99 a year). Without it, the app installs only on
   your own phone and expires after 7 days. Needed from phase 4.
3. **Firebase:** in project `transittracker-633f552b`, add an iOS app with the bundle id, download
   `GoogleService-Info.plist`, and enable Google sign-in's iOS client. Needed from phase 3.
4. **APNs key:** create an APNs auth key (.p8) in the Apple Developer site and upload it to
   Firebase > Project settings > Cloud Messaging. Needed from phase 4.
5. **A real iPhone** for push, location and TestFlight testing.
6. **App Store Connect:** create the app record, then invite testers. Phase 6.

## 4. Phases

Each phase ends in a pull request that is reviewed and merged before the next one starts. The
Android and server builds must stay green in every phase (`./gradlew build` on Linux is
unchanged; the Android app still builds where an SDK is present).

### Phase 1: the shared code compiles for iOS

- `tt.ios` flag in `settings.gradle.kts`: true on macOS hosts unless `-Ptt.ios=false`.
- iOS targets on the four KMP modules; `iosMain` source sets with every iOS actual from section 1
  except sign-in and push (Darwin engine, native SQLite driver, zstd via cinterop, file and
  key-value stores, network status, `Caches`).
- iOS tests: port the existing `commonTest` suites to run on the simulator target
  (`iosSimulatorArm64Test`), plus tests for the iOS stores, driver and decompressor modelled on
  the Android `androidHostTest` ones.
- Done when: `./gradlew :app:ui:linkDebugFrameworkIosSimulatorArm64` and
  `./gradlew iosSimulatorArm64Test` succeed on the Mac, and `./gradlew build -Ptt.ios=false`
  still succeeds.

### Phase 2: the demo app runs in the simulator

- `/iosApp` Xcode project (SwiftUI `App`, a `UIViewControllerRepresentable` around
  `ComposeUIViewController`), with the Kotlin framework built by a Gradle run-script phase.
- `IosPlatformServices` in `app/ui/src/iosMain`: location, notification permission, open URL,
  version, reduce motion, low power mode. `updater` and `accounts` are null.
- The demo graph (`AppDeps.fake`, like Android's `demo` flavour) as an Xcode scheme.
- Safe areas, the keyboard, the edge-swipe back gesture, light and dark appearance, the app
  icon and launch screen (from the existing Android assets; do not redraw sprites).
- `Info.plist` usage strings for location and notifications; a `PrivacyInfo.xcprivacy` privacy
  manifest.
- Done when: the app builds and launches in the iPhone simulator, every screen in the debug
  gallery opens, and screenshots of the main screens match the JVM screenshot harness
  (`app/ui` screenshot task) apart from system chrome.
- As built:
  - The shell is UIKit (an app and scene delegate and a root view controller around
    `ComposeUIViewController`), not SwiftUI, so the root view controller can set the status bar
    style from the app's theme. It also handles the edge-swipe back.
  - iOS has no usage string for notifications (the permission prompt has none), so only
    location has one.
  - The privacy manifest declares no tracking and the required-reason APIs. Its collected-data
    list waits for phase 6, when the live app's data use is known.
  - Screenshot comparison: `iosApp/README.md`. Every shot in the catalogue matches apart from
    the system keyboard and the downscaled transition filmstrips, once the harness renders at
    the phone's 3x. The fake live data now keeps its trips in timetable order: Kotlin/Native's
    `HashMap` iterates differently from the JVM's, which had reordered the demo's vehicles.

### Phase 3: the live app signs in and shows real data

- The live graph: `TransitCoreFactory` against `https://tt.finnjones.me` (or a build-time
  server address, as on Android).
- Firebase via Swift Package Manager; Google sign-in and the Firestore-backed saved data in
  Swift, exposed to Kotlin through `AccountService` and the cloud key-value store interface.
  Invite codes remain the fallback.
- Done when: in the simulator, sign-in with an allow-listed Google account works, timetable
  packs download and open, live departures show, and saved trips and places from the Android
  phone appear.

### Phase 4: push notifications on a real iPhone

- Push capability and `AppDelegate` wiring; FCM token sent with `platform = "ios"`; tapping a
  notification opens the right trip (same data keys as `NotificationData.kt`).
- Optional server change: the `apns` block from section 1, with a test in
  `FcmPushSenderTest`.
- Done when: a watch on a real iPhone receives a delay notification from `tt-admin`'s test push
  and the tap opens the trip.

### Phase 5: iPhone feel and checks

- VoiceOver labels on the custom controls, Dynamic Type limits, haptics where Android vibrates.
- Lifecycle: refresh on foreground, stop polling in the background (as Android does).
- Performance: sprite animation and the board at 60/120 Hz on a real device; memory with
  large packs.
- Done when: a written test pass over every screen on a real iPhone finds no blocking issue.

### Phase 6: TestFlight, CI and (later) the App Store

- Signing with automatic provisioning; archive and upload to TestFlight.
- A GitHub Actions job on a `macos` runner that runs phase 1's iOS tests and builds the
  simulator app on every pull request.
- For the App Store: Sign in with Apple (D3), screenshots, privacy "nutrition label" answers
  (location, account), the privacy policy URL (`docs/privacy-policy.md`), account deletion
  (already in the app).

## 5. Risks

| Risk | Mitigation |
|---|---|
| zstd cinterop is the fiddliest build step | Do it first in phase 1; the zlib/LZFSE fallback (D1) needs only a small server change |
| Compose on iOS differs in text input, scrolling feel and gestures | Phase 2 checks every screen; fixes stay in `commonMain` or behind `PlatformServices` |
| Firebase sign-in from Kotlin is awkward | Keep Firebase in Swift and pass it in through the existing Kotlin interfaces |
| iOS background limits | The app already relies on server push, not background polling, so nothing is lost |

## 6. Running it with Claude Code

Run every phase on the Mac, in a **local** Claude Code session (the desktop app, or `claude` in
a terminal) opened on this repository. Turn on auto mode so it can work without stopping for
each command. To follow it from your phone, start Remote Control (`/remote-control`).

For each phase: pull `main`, start a new session, paste that phase's goal below, and review the
pull request when it stops. Between phases, do any section 3 steps the next phase needs.

`/goal` keeps Claude working until the condition is met. A small model checks the condition
after each turn by reading the conversation; it does not run anything itself. So each condition
asks for command output to be shown, and has a turn limit.

**Phase 1**

```
/goal Phase 1 of docs/ios-port-plan.md is complete. After the last code change, `./gradlew :app:ui:linkDebugFrameworkIosSimulatorArm64`, `./gradlew iosSimulatorArm64Test` and `./gradlew build -Ptt.ios=false` have each been run and printed BUILD SUCCESSFUL, and the last lines of each run are shown. No existing test was deleted, skipped or weakened. The work is committed on a new branch and a pull request is open. If a decision in section 2 needs me, stop and ask. Stop after 40 turns at most and report what is left.
```

**Phase 2**

```
/goal Phase 2 of docs/ios-port-plan.md is complete. After the last code change, the iosApp Demo scheme has been built with xcodebuild for an iPhone simulator and printed BUILD SUCCEEDED, the app has been launched in the simulator, every screen in the debug gallery has been opened and screenshotted, and each screenshot has been compared with the JVM screenshot harness, with any differences listed and fixed or explained. The phase 1 commands still pass, shown by their output. The work is committed on a new branch and a pull request is open. Stop after 40 turns at most and report what is left.
```

**Phase 3**

```
/goal Phase 3 of docs/ios-port-plan.md is complete. After the last code change, the iosApp live scheme builds for the simulator (BUILD SUCCEEDED shown); in the simulator the app reached the Home screen against the live server, a timetable pack downloaded and opened, and live departures appeared, shown by screenshots or logs. Google sign-in has been tested by me, or you have asked me to test it and I have confirmed it works. The phase 1 commands still pass. The work is committed on a new branch and a pull request is open. Stop after 40 turns at most and report what is left.
```

**Phases 4 to 6** need a real iPhone and the Apple and Firebase steps in section 3. Work through
them together, phase by phase, rather than as an unattended goal. Ask Claude for "phase 4 of
docs/ios-port-plan.md" and test each step on the phone yourself.

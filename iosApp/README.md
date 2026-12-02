# iosApp: the iOS shell

The iPhone app. Every screen is the shared Compose UI in `app/ui` (built as the static
`TransitTrackerUi.framework`); this Xcode project only hosts it. Plan:
[docs/ios-port-plan.md](../docs/ios-port-plan.md).

| | |
|---|---|
| Target / scheme | `Demo`: the fake core, planner, sample trips and places on the real clock, like Android's `demo` flavour. Nothing is stored and no server is contacted. The live app (real server, sign-in) is phase 3. |
| Bundle id | `app.transittracker.demo` (the live app will be `app.transittracker`) |
| Minimum iOS | 17.0, iPhone only |
| Needs | A Mac with Xcode (with the iOS platform) and JDK 21 |

## Build and run

Open `iosApp/iosApp.xcodeproj` in Xcode, pick the `Demo` scheme and an iPhone simulator, and
run. Or from the repository root:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme Demo -configuration Debug -destination 'platform=iOS Simulator,name=iPhone 16' -derivedDataPath iosApp/build build
```

The target's first build phase, "Compile Kotlin framework", runs
`./gradlew :app:ui:embedAndSignAppleFrameworkForXcode`, which builds the framework for the
configuration and SDK being built and copies the Compose resources (fonts, sprites, the base map)
into the app. The app links it from `app/ui/build/xcode-frameworks/<configuration>/<sdk>`, and
links the system SQLite (`-lsqlite3`) the timetable reader uses.

## What is where

| File | |
|---|---|
| `iosApp/AppDelegate.swift`, `SceneDelegate.swift` | Entry point and the one window. A UIKit life cycle rather than SwiftUI, so the root view controller can set the status bar style (below). |
| `iosApp/RootViewController.swift` | Hosts the Compose view controller full screen (Compose keeps clear of the bars, the notch and the keyboard itself with `WindowInsets.safeDrawing`). Status bar icons follow the app's theme, light on Night and dark on Day, whatever the system appearance; a swipe in from the left edge is system back. |
| `app/ui/src/iosMain/.../ios/IosApp.kt` | The Kotlin side: `makeDemoHost` (the demo graph, foreground and background, back) and the debug-only `makeShotHost`. |
| `app/ui/src/iosMain/.../platform/IosPlatformServices.kt` | Location (When In Use), notification permission, links, version, Reduce Motion and Low Power Mode. |
| `Configuration/Info.plist` | Location usage string, launch screen (the Night screen colour), orientations. |
| `iosApp/PrivacyInfo.xcprivacy` | Privacy manifest: no tracking; required-reason APIs. |
| `iosApp/Assets.xcassets` | The app icon and launch colour. The icon is made from the Android icon by `scripts/make-app-icon.swift`; never draw it by hand. |

## Screenshots against the JVM harness

Debug builds open one screenshot from the catalogue (what Settings > Debug gallery lists) when
launched with `-ttShot <name>`, drawn exactly as the JVM harness draws it. To compare every shot,
with the Debug Demo app installed on a booted simulator:

```bash
TT_SHOT_DENSITY=3 ./gradlew :app:ui:screenshots
```

```bash
iosApp/scripts/screenshots.sh
```

```bash
swift iosApp/scripts/compare-screenshots.swift
```

The first renders the catalogue on the JVM at the phone's 3x (at the harness's usual 2x, text
line heights round to other pixels and rows drift a pixel or two apart down a screen). The second
opens each shot in the simulator and screenshots it once the app says it has drawn (a debug
build takes several seconds over the transition filmstrips). Results are in
`iosApp/build/screenshot-diff/`: `report.csv` (worst first) and, per shot, JVM | iOS |
differences, leaving out the status bar and home indicator.

What still differs, and why:

| Shot | |
|---|---|
| `plan-form-search` | The system keyboard: the search field has focus, so iOS opens it (as Android would). The harness has no keyboard, and no window focus, so its field is drawn unfocused. |
| `transition-*` | The filmstrips are up to 2396 dp wide and drawn at a sixth of their size to fit the phone, so the small text resamples differently. The frames themselves match. |

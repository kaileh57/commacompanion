# comma companion

A native companion app for comma devices, built twice: Jetpack Compose on Android and SwiftUI on iOS. Both apps share one layout, one set of design tokens and the same copy.

This is a UI mock. Every vehicle, drive and device value is demo data, and neither app connects to a comma device or to comma's servers. The project is unofficial and is not affiliated with comma.ai.

![Home and drive screens on Android and iOS](docs/showcase.png)

## Repository layout

| Path | Contents |
| --- | --- |
| `core/` | Kotlin Multiplatform module with the state models, demo data and route maths. No UI. |
| `android/` | Android app: Compose screens, the Filament 3D car, Google Maps and Android Auto. |
| `ios/` | iOS app: SwiftUI screens, MapKit and an Xcode project with no package dependencies. |
| `tools/` | Python and Blender scripts that generate icons, palettes, map blocks and car meshes. |
| `tokens.json` | Design tokens. Both platform palettes are generated from this file. |
| `DESIGN.md` | The original design brief. The apps depart from it in places, for example they do not draw the comma device on the car. |
| `CLAUDE.md` | Rules for coding agents: banned patterns, spacing scale and file size limits. |
| `licenses/` | Attribution for the car meshes and the Lucide icons. |
| `LICENSE` | The MIT licence for the code. |

The Gradle root is the repository root, so the Android modules are `:core` and `:android`.

## Run the Android app

You need JDK 17 or later and the Android SDK with the API 36 platform. Android Studio installs both. From a terminal, point Gradle at the SDK with the `ANDROID_HOME` environment variable or an `sdk.dir` line in a `local.properties` file.

With an emulator running or a phone attached, install and start the app:

```bash
./gradlew :android:installDebug
adb shell am start -n app.comma.companion/app.comma.MainActivity
```

To work in Android Studio instead, open the repository root and run the `android` configuration.

### Optional: add a Google Maps key

Without a key, the app draws its own offline map and a built-in demo route. With a key, it uses Google Maps tiles, place search and real routes. The build reads the key from the `MAPS_API_KEY` environment variable:

```bash
MAPS_API_KEY=YOUR_KEY ./gradlew :android:installDebug
```

On a Mac, the build also reads a login Keychain item named `comma-maps-api-key`. The key needs the Maps SDK for Android, Places API (New) and Routes API enabled. The app stops at 300 searches and 60 route requests a day. Device tests build without the key, so they don't spend against it.

## Run the iOS app

You need a Mac with Xcode. The project targets iOS 18 and was built with Xcode 27.3.

To run from Xcode, open `ios/Comma.xcodeproj`, pick a simulator and click **Run**.

To run from a terminal, boot a simulator and use the build script, which builds, installs and launches the app:

```bash
open -a Simulator
ios/build.sh
```

The script passes extra arguments to the app. The following arguments are the most useful ones:

| Argument | Effect |
| --- | --- |
| `-reset` | Start from fresh demo data. |
| `-showcase` | Play a scripted tour of every screen. |
| `-screen NAME` | Open one screen, for example `drives`, `theme`, `picker`, `drive` or `turns`. |
| `-pace N` | Run the demo drive at 1, 2, 4 or 8 times speed. |
| `-theme NAME` | Start in one theme. |

`ios/shot.sh NAME -- ARGS` relaunches the app with those arguments and saves a screenshot to `ios/shots/NAME.png`.

## Run the tests and checks

```bash
./gradlew :core:jvmTest                         # model and route tests
./gradlew :android:designCheck                  # design rules, needs Python 3
./gradlew :android:lintDebug
./gradlew :android:connectedDebugAndroidTest    # UI tests, needs a device or emulator
```

The design check fails the build on raw hex colours, off-scale spacing, hardcoded font sizes, gradients and long strings in UI rows. `.claude/settings.json` runs the same check after every edit that Claude Code makes.

The iOS app has no automated tests.

## How the two apps relate

The Android app depends on `core` for all of its state. The iOS app does not link `core`. The Swift files in `ios/Comma/Core` are hand ports of the same models, so a change to a model in `core` needs the matching change there.

`core` has an opt-in iOS framework target (`./gradlew -Pios ...`, framework name `CommaCore`). Nothing uses it and it is untested.

The apps differ in these places:

- Maps: Android uses Google Maps, or its offline map without a key. iOS uses MapKit, which picks its own route, has no per-step timing and draws 3D buildings.
- Lane prompts: Android shows signal, nudge and lane-change prompts during a drive. iOS shows only keep-left and keep-right.
- Picture-in-picture: Android shrinks the drive into a floating window when you leave the app. iOS has no counterpart.
- Android Auto: the Android app includes a car screen. There is no CarPlay screen.
- Type and controls: Roboto and Material controls on Android, San Francisco and native toggles on iOS.

## Change the design

Colours come from `tokens.json`. After you edit that file, regenerate both palettes:

```bash
python3 tools/tokens.py        # android/src/main/kotlin/app/comma/ui/Palette.kt
python3 ios/tools/tokens.py    # ios/Comma/Design/Palette.swift
```

Spacing, radii and type sizes use the 4, 8, 12, 16, 24 and 32 scale through the token objects on each platform. Read `CLAUDE.md` before you add UI. It lists the patterns that the design check and code review reject.

A UI change belongs on both platforms. Keep the layout and copy the same, and use each platform's own components.

## Assets and licences

The car wireframes are baked from Creative Commons Attribution 4.0 models by the scripts in `tools/vehicle`. `licenses/Vehicles.txt` credits each author and lists the changes. The icons are from Lucide under the ISC licence. The demo camera clips are rendered in Blender by `tools/media/coast.py` and contain no real footage.

The code is under the MIT licence in the `LICENSE` file. The car meshes and icons keep their own licences.

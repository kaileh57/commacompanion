# comma companion

A native companion app for comma devices, built twice: Jetpack Compose on Android and SwiftUI on iOS. Both apps share one layout, one set of design tokens and the same copy.

The Android app pairs with a comma running TurnPilot over Bluetooth and sends it routes. Without a paired comma, both apps run on demo data, and neither connects to comma's servers. The project is unofficial and is not affiliated with comma.ai.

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

Without a key, the app draws its own offline map and a built-in demo route. With a key, it uses Google place search and real routes, and a build that carries the key also draws Google Maps tiles. To use your own key without building the app, open **Location & Nav**, tap **Google Maps key** and paste it. The app keeps it encrypted with the Android Keystore and sends it only to Google. The Maps SDK reads a key only from the APK's manifest, so a pasted key does not turn on Google's map tiles.

The published APK draws Google's map with a second key, set as the `MAPS_TILES_KEY` repository secret. Restrict that key to the Maps SDK for Android, which Google does not charge for, so a copy taken from the public APK can only draw maps. The build puts it only in the manifest, and search and routes never use it. Before Gradle runs, CI asks Places, Routes and Geocoding with the key and stops unless each refuses it. A refusal does not prove the key's restriction, so check in the Google Cloud console that the key allows only the Maps SDK for Android.

The build reads the key from the `MAPS_API_KEY` environment variable:

```bash
MAPS_API_KEY=YOUR_KEY ./gradlew :android:installDebug
```

On a Mac, the build also reads a login Keychain item named `comma-maps-api-key`. The key needs the Maps SDK for Android, Places API (New) and Routes API enabled. The app stops at 300 searches and 60 route requests a day. Device tests build without the key, so they don't spend against it.

## Drive with TurnPilot

The Android app sends routes to a comma running [TurnPilot](https://github.com/kaileh57/turnpilot), a sunnypilot fork that follows a route the phone plans. The phone talks to the comma over sunnypilot's own Bluetooth pairing, so it needs no cloud account and no shared Wi-Fi. The iOS app shows trips but does not send them.

### Install

Every push to `main` runs the tests and publishes a new APK as its own release, numbered `v0.1.<build>`. Its only Google key draws the map, and Google does not charge for that. On the phone:

1. Open https://github.com/kaileh57/commacompanion/releases/latest/download/commacompanion.apk and open the downloaded file.
2. Allow your browser to install apps when Android asks.

Each build is signed with the same key, so a new APK installs over the last one and keeps the comma's pairing. To get updates as they ship, add `https://github.com/kaileh57/commacompanion` to [Obtainium](https://github.com/ImranR98/Obtainium).

A build of your own is version 0.1.1, older than any published one, so install it with `adb install -r -d`.

To build it yourself, run `./gradlew :android:assembleDebug` and install `android/build/outputs/apk/debug/android-debug.apk`. A build made with a Google Maps key carries that key inside the APK. Restrict the key in the Google Cloud console to the package `app.comma.companion` and your signing certificate before you share the file.

### Pair the comma

1. On the comma, open **Connect phone**. It shows an eight-digit code.
2. In the app, open the car list at the top of the home screen and tap **Pair comma**.
3. Type the code and tap **Pair**. Allow **Nearby devices** when Android asks.
4. The app shows six digits. Check that the comma shows the same six, then tap **Allow** on the comma.

The comma joins the car list. The app reconnects by itself while it is open or a drive is running. To unpair, tap **Bluetooth** on the home screen, then **Forget comma**. Remove the phone on the comma too.

### Drive

1. Tap **Start Drive**, search for a place and check the route.
2. Tap **Start Drive** again. The trip bar reads **On car** once the comma confirms the route. If the comma does not confirm it within 5 seconds, the bar says why; tap it to send the route again.
3. The trip screen follows the comma's own position and route state. When openpilot can't make a turn, the comma asks the phone for a new route and the app answers on its own.
4. Tap **End**, or end the drive on the comma.

The app never controls the turn signal. On a car where openpilot can't signal, such as a 2016 Prius, the lane prompts ask the driver to use the stalk.

With a paired comma, places come from Photon and routes from the Valhalla server run by FOSSGIS, both built on OpenStreetMap. Those services receive the search text and the car's position. Google Maps is not used for a paired comma. The route server is a single volunteer server with no uptime promise, so the app asks it at most once a second and says so plainly when it fails.

### Debug a trip

Every route document the app writes to the comma is saved as one JSON line in `trip-<start time>.jsonl`. Copy them off the phone with:

```bash
adb pull /sdcard/Android/data/app.comma.companion/files/turnpilot
```

Debug builds also carry a stand-in comma, `StandIn` in `android/src/debug`, that sets the link, car position and route answers by broadcast. Use it to check the car screens on an emulator, which has no comma to pair with.

With the `turnpilot` repository checked out beside this one, `:android:testDebugUnitTest` pairs with sunnypilot's own Bluetooth engine and has TurnPilot's parser read the app's route documents. To also send one real Photon search and one Valhalla route, set `OSM_LIVE=1`.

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

The car wireframes are baked from Creative Commons Attribution 4.0 models by the scripts in `tools/vehicle`. `licenses/Vehicles.txt` credits each author and lists the changes. The icons are from Lucide under the ISC licence. The Bluetooth link uses Bouncy Castle under the MIT licence, credited in `licenses/Crypto.txt`. Places and routes for a paired comma use OpenStreetMap data, credited in `licenses/Maps.txt`. The demo camera clips are rendered in Blender by `tools/media/coast.py` and contain no real footage.

The code is under the MIT licence in the `LICENSE` file. The car meshes and icons keep their own licences.

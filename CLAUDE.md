# Working in this repo

## Mobile apps: change iOS and Android together

The game has two native mobile apps that share the same C client (`Source/Client/*.c`) and the same
interface, screen for screen:

- iOS: `Source/Client/ios/` (SwiftUI, `ios.c`)
- Android: `Source/Client/android/` (Jetpack Compose, `android.c`)

When a mobile change is requested, make it in **both** apps unless the request says it's for only one.
The Kotlin files follow the Swift files' structure and names (`GameModel.swift` ↔ `GameModel.kt`,
`GameView.swift` ↔ `GameView.kt` / `WideHUD.kt` (iPad / tablet held sideways), `Sheets.swift` ↔ `Sheets.kt` / `Guide.kt` / `SettingsSheet.kt`,
`LoginView.swift` ↔ `LoginView.kt`, `Bridge.swift` ↔ `Platform.kt` / `Native.kt` / `MainActivity.kt`).

- Shared C behaviour for both apps goes under `TLG_APP` (`platform.h`); use `TLG_IOS` / `TLG_ANDROID` only for
  what is truly platform-specific.
- A new C function the interface calls needs a declaration in the iOS bridging header
  (`ios/TheLastGate/TheLastGate-Bridging-Header.h`) and a JNI wrapper in `android.c` plus an `external fun` in `Native.kt`.
- Geometry in the Android interface is in dp, matching iOS points.
- Build both: iOS with Xcode (`ios/README.md`), Android with `./gradlew assembleDebug` in `Source/Client/android`
  (`android/README.md`).

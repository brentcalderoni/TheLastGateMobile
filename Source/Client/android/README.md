# The Last Gate for Android

A native Android app, the counterpart of the iOS app in `../ios`: the same C client as on Windows, Linux,
in the browser and on iOS, compiled for Android with SDL2 (OpenGL ES rendering, SDL audio, real TCP
connections to the game server). The touch interface around the map is Jetpack Compose, ported
screen for screen from the iOS app's SwiftUI.

```
Compose interface (app/src/main/java/com/thelastgate/client/*.kt)   HUD, bag, character, chat, settings, login form
        |   Native.kt (JNI) -> ui_state() / ui_queue() / ...         the same C functions the iOS app and web/mobile-ui.js use
the game (../*.c, -DTLG_SDL -DTLG_ANDROID)                           engine, network, mobile.c touch map, android.c
        |   SDL2 (its Java side: SDLActivity)                        window, OpenGL ES renderer, audio
Android
```

## Building

Needs the Android SDK with NDK 29.0.14206865 and CMake 3.31.6 (`sdkmanager "ndk;29.0.14206865" "cmake;3.31.6"
"platforms;android-37.2"`), JDK 17 and Python 3. Once:

    cd Source/Client/android
    ./fetch-deps.sh          # downloads SDL2 and libpng into deps/ (or copies the iOS app's), prepares SDL's Java side

Then build and install on a connected phone (or open this folder in Android Studio):

    ./gradlew installDebug

**Build option:** `./gradlew assembleDebug -PnoMapExtras` leaves out keeping the explored map between runs
(`TLG.map` is neither read nor written), as
`TLG_NO_MAP_EXTRAS=1` does for iOS. See `../platform.h`.

**Game data:** the graphics (`gx00`, `gfx/`) and sounds (`sfx/`) are by default the set the live server's
Windows client ships (`Resources/Server Files`); `./gradlew assembleDebug -PgameData=vanilla` takes the ones
that came with this source (`Resources/Packaged Files`) instead. iOS: `TLG_GAME_DATA=vanilla`.

The `bundleGame` task (`bundle-game.sh`) copies the graphics and sounds from `Resources/` into the APK's
assets (generating `pnglib` once, cached in `deps/game`).

**Signing:** a release build is signed with the release keystore when `TLG_KEYSTORE_FILE`,
`TLG_KEYSTORE_PASSWORD`, `TLG_KEY_ALIAS` and `TLG_KEY_PASSWORD` are set (GitHub Actions sets them from the
repo's `ANDROID_KEYSTORE_*` / `ANDROID_KEY_*` secrets, see `.github/workflows/android.yml`); without them it
is signed with the debug key, so it still installs, but not over a release.

## How it plays

The same as the iOS app (see `../ios/README.md`): the map fills the screen; tap to walk, pinch to zoom, hold
anything for a radial menu; Select / Use / Attack drag-to-target buttons, the spell bar with respell macros,
Blast and Pent buttons; Bag, Character (stats and quests), Chat with channel tabs and the Online list, Map,
the Gear Guide, Settings; native Shop, Notice and Waypoints panels; item cards; notices as popups.

A **tablet held sideways** (the shorter side 600 dp or more) gets the iPad's layout: the bag and gear docked
top left, vitals top middle, a live minimap bottom left, Hero / Chat / Map / Fightback / Spell ignore /
Settings buttons top right (no ⋯ menu) above eight lines of chat, and the spell bar as a two-row block bottom right.
Settings offers **touchpad mode** there: a pad under the chat moves a cursor over the map (tap: click, double
tap: right click), with Shift / Ctrl / Alt keys where the minimap was. Upright, a tablet looks like a phone.

Android differences:

* **Back** closes what's open (a radial menu, a confirmation, the item card, a panel, the ⋯ menu), innermost
  first. With nothing open it sends the app to the background, keeping the game, as switching away does.
* **Load / Save** character files (`.moa`) use Android's document pickers (Downloads, Google Drive, a USB
  drive...); screenshots open the share sheet.
* Game data ships in the APK and is unpacked into the app's files folder on first launch (again only when
  an update brings different data). Settings (`TLG.dat`) and the unique ID are kept next to it.
* The screen stays on while playing.

## Leaving the app and the connection

When the player switches away, the game loop keeps running (without drawing) and stays connected; Android
may stop it after a while. When the app comes back and the connection is gone (or the server logged the
character out for being idle meanwhile), it **logs in again by itself**, as on iOS, with the "Reconnecting…"
banner and its *Back to login* button.

## Code

| File | |
|---|---|
| `../android.c` | Android platform layer: paths, non-blocking IPv6-capable connect, background state, the JNI functions, calls into Kotlin |
| `../platform.h` | `TLG_APP` (iOS and Android): the `app_*` functions both apps provide |
| `../socket.c` | `TLG_APP`: reconnect instead of quitting (`so_session_check`), notices server-closed connections |
| `../mobile.c`, `../mobile_ui.c` | the touch layout and its state/actions, shared with iOS and the browser build (`TLG_TOUCH`); on Android `mobile.c` lays out in dp, like iOS points |
| `MainActivity.kt` | SDL's activity: unpacks the game data, lays the Compose interface over SDL's view, document pickers, Back, background |
| `Native.kt` | the JNI functions (into the game) and the calls the game makes (`tlg_ui_*` on iOS) |
| `GameModel.kt` | reads `ui_state()` / `ui_log()` / `web_login_state()`, sends actions (port of `GameModel.swift`) |
| `Platform.kt` | theme, haptics, files, sprites, the map's touch surface, tap / hold / radial gestures (from `Bridge.swift` and `GameView.swift`) |
| `GameView.kt`, `Sheets.kt`, `LoginView.kt`, `Shared.kt` | the interface |
| `WideHUD.kt` | a tablet held sideways: the corner layout, panel buttons, docked minimap, touchpad mode (the iPad parts of `GameView.swift`) |

### Threads

SDL runs the game loop on its own thread; Compose runs on Android's main thread. On iOS both are the main
thread, so the interface only ever runs between two steps of the game loop. `android.c` keeps that
guarantee with one lock: the game thread holds it except while it sleeps (`Sleep` / `SDL_Delay` are
`app_delay()` on Android, `platform.h`), and every JNI call into the game takes it. Calls from the game to
Kotlin only post work to the main thread, so they never wait for it. Polling calls (`ui_state`, `ui_log`, ...)
give up after 50 ms rather than freeze the interface while the game is busy (loading).

When you change the interface on one app, make the same change on the other: the Kotlin files follow the
Swift files' structure and names.

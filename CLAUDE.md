# Working in this repo

## This repo is for client development only; the server lives upstream

This repo (`brentcalderoni/TheLastGateMobile`) holds only the clients. There is no server code here. The
live server lives in **https://github.com/ZarroTsu/TheLastGate** (branch `master`; pending changes in its
[pull requests](https://github.com/ZarroTsu/TheLastGate/pulls)), and every client change must keep to the
server contract that repo defines: packets, commands, chat lines, NPC talk, game rules and numbers.

- Never change the protocol or the game's rules from this side: the clients follow the server, not the
  other way round. A feature that needs something new from the server is a change for upstream first.
- Whenever server behaviour matters (what the server sends or accepts, its rules or odds), read the latest
  upstream: `git fetch https://github.com/ZarroTsu/TheLastGate.git master`, then read files from
  `FETCH_HEAD` (`git show FETCH_HEAD:Source/Server/talk.c`); `gh pr list -R ZarroTsu/TheLastGate` shows changes on
  their way. Say which upstream commit an answer or a change is based on.
- Comments in the client that name server files (`Server/talk.c`, `Source/Server/use_driver.c`, ...) mean
  those files in the upstream repo.

## Change iOS, Android and the web / desktop app together

The game has three clients that share the same C client (`Source/Client/*.c`) and the same
interface, screen for screen:

- iOS: `Source/Client/ios/` (SwiftUI, `ios.c`)
- Android: `Source/Client/android/` (Jetpack Compose, `android.c`)
- Web and the Electron desktop app: `Source/Client/web/` (`mobile-ui.js`, `web.c`); the desktop app in
  `web/electron/` wraps the same page, so a change to `mobile-ui.js` is a change to both

Every change goes to **all three** (iOS, Android, and web / Electron) unless the request says otherwise.
A change to one app's interface needs the same change in the other two before it's done.

The Kotlin files follow the Swift files' structure and names (`GameModel.swift` ↔ `GameModel.kt`,
`GameView.swift` ↔ `GameView.kt` / `WideHUD.kt` (iPad / tablet held sideways), `Sheets.swift` ↔ `Sheets.kt` / `Guide.kt` / `SettingsSheet.kt`,
`LoginView.swift` ↔ `LoginView.kt`, `Bridge.swift` ↔ `Platform.kt` / `Native.kt` / `MainActivity.kt`).

- Shared C behaviour for every client needs no `#if`; `TLG_APP` (`platform.h`) is the two native apps only (not
  the web), and `TLG_IOS` / `TLG_ANDROID` / `TLG_WEB` only for what is truly platform-specific.
- A new C function the interface calls needs a declaration in the iOS bridging header
  (`ios/TheLastGate/TheLastGate-Bridging-Header.h`) and a JNI wrapper in `android.c` plus an `external fun` in `Native.kt`.
- Geometry in the Android interface is in dp, matching iOS points.
- Build all three: iOS with Xcode (`ios/README.md`), Android with `./gradlew assembleDebug` in `Source/Client/android`
  (`android/README.md`; the shell has no Java of its own: `JAVA_HOME=/opt/homebrew/opt/openjdk@17`), and the web
  client with `make -f Makefile.web` in `Source/Client` after `source ~/emsdk/emsdk_env.sh` (`web/README.md`;
  the desktop app: `npm run web` then `npm run dist:mac` / `dist:win` / `dist:linux` in `web/electron`).

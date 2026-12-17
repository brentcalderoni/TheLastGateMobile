# The Last Gate desktop app

The browser client (`web/`) in its own window, for macOS, Windows and Linux, built with Electron.

```
app window (index.html + index.wasm)  --WebSocket-->  web/server.js in the app (127.0.0.1)  --TCP-->  game server :5555
```

The app runs `web/server.js` inside itself, on the player's own computer only, so each player
connects to the game server from their own machine, as with the Windows client. Nothing needs
hosting. The app holds only the compiled client (`.wasm`, the page's scripts and the game data), not its source.

## How it differs from the web version

* **The explored map isn't kept between runs** (`TLG_NO_MAP_EXTRAS`). This is left out of the build (`platform.h`),
  not just hidden.
* **No Select / Use / Attack buttons** (the page's `?acts=0`): the mouse does those, as in the classic game.
  The Use button's Pent mode and the Attack button's Blast mode go with them.
* Ctrl+W, Ctrl+T, Cmd+1–5 and the other browser shortcuts go to the game (they cast spells), not to a browser.
* Windows / Linux: no menu bar, so Alt and the F keys stay the game's. macOS keeps a small menu (copy and paste
  need it); F12 opens the developer tools in `npm start` only.
* Leaving mid-game asks first. Links open in the browser. Save opens a save dialog.
* Several copies of the app can run at once (another character in each), up to 16. Opening the app again on
  Windows / Linux starts another copy; on macOS, File → New Copy of the App (Cmd+Alt+N), since the Dock and
  Finder only bring the running copy forward. File → New Window (Cmd+Shift+N) is another window in the same copy,
  sharing its settings.
* Settings are kept in the app's own storage, separate from any browser's. The first copy running keeps them as
  before, on port 47731 on 127.0.0.1; the second copy has its own settings and window size (in `Instance 2` in the
  app's storage folder) on port 47732, and so on. Copy N remembers what copy N had last time. If something else
  holds a copy's port, it takes another and starts with fresh settings that run.

## Build

Once: the Emscripten SDK (see `web/README.md`) and Node 18+, then in this folder:

    npm install

Each time:

    source ~/emsdk/emsdk_env.sh
    npm run web          # the client without the map extras: dist/ (obj-electron/ for the objects)
    npm start            # try it
    npm run dist:mac     # out/*.dmg (Apple Silicon and Intel)
    npm run dist:win     # out/*Setup*.exe
    npm run dist:linux   # out/*.AppImage

All three can be built on a Mac. Each download is about 130–150MB: Electron's Chromium plus about 20MB of game data.
Only the gzipped copies in `dist/` go into the app; the server sends those to the window.

## Signing

* **macOS:** the release builds (`.github/workflows/mac.yml`) are signed with a *Developer ID Application*
  certificate and notarized, so they open without a warning. `npm run dist:mac` on your own Mac signs with
  a Developer ID certificate in your keychain if there is one, and notarizes when `APPLE_API_KEY` (the
  `.p8`'s path), `APPLE_API_KEY_ID` and `APPLE_API_ISSUER` are set; otherwise it skips that step.
* **Windows:** SmartScreen's "Windows protected your PC" → More info → Run anyway, until the installer is
  code-signed (`build.win` signing options) or has built up a reputation.

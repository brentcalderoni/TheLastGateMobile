# The Last Gate for iPhone and iPad

A native iOS app: the same C client as on Windows, Linux and in the browser, compiled for
iOS with SDL2 (Metal rendering, SDL audio, real TCP connections to the game server). The touch
interface around the map is SwiftUI.

```
SwiftUI interface (ios/TheLastGate/*.swift)    HUD, bag, character, chat, settings, login form
        |   ui_state() / ui_queue() / ...       the same C functions web/mobile-ui.js uses
the game (../*.c, -DTLG_SDL -DTLG_IOS)          engine, network, mobile.c touch map, ios.c
        |   SDL2                                window, Metal renderer, audio
iOS
```

## Building

Needs Xcode (and Python 3, which comes with it). Once:

    cd Source/Client/ios
    ./fetch-deps.sh          # downloads SDL2 and libpng into deps/, builds SDL2.xcframework

Then open `TheLastGate.xcodeproj`, choose your team under *Signing & Capabilities* (and a
different bundle identifier if needed), and run on your device.

The *Bundle game data* build phase (`bundle-game.sh`) copies the graphics and sounds from
`Resources/` into the app (generating `pnglib` once, cached in `deps/game`).

**Build option:** set the `TLG_NO_MAP_EXTRAS` build setting to `1` (target ▸ Build Settings, or
`xcodebuild ... TLG_NO_MAP_EXTRAS=1`) to leave out keeping the explored map between runs (`TLG.map` is neither read nor written). See `../platform.h`.

**Game data:** the graphics (`gx00`, `gfx/`) and sounds (`sfx/`) are by default the set the live server's
Windows client ships (`Resources/Server Files`); the build setting `TLG_GAME_DATA=vanilla` (e.g.
`xcodebuild ... TLG_GAME_DATA=vanilla`) takes the ones that came with this source (`Resources/Packaged Files`).

The project is generated from `project.yml` with [XcodeGen](https://github.com/yonaskolb/XcodeGen):
run `xcodegen` here after changing it (or after adding a C source file).

## How it plays

* Same touch interface as the browser version on phones: the map fills the screen; tap to walk,
  pinch to zoom; hold anything for a ring of choices around your finger (slide onto one and let go). On the map, holding aims a little above your finger: a box shows the tile (and a red one whoever it reaches, a blue one the item); slide to move it, rest to open the ring, which locks the target so it stays put while you walk (let go before the ring opens to cancel). Drag **Select / Use / Attack** onto the map (it aims above your finger the same way), or tap **Select** for the nearest enemy (tap again to cycle; players, no-fight tiles and dying characters are skipped); the ⋯ in the chat box's corner for
  Bag, Hero, Chat, Map, zoom and Settings. Haptic feedback on long presses and drag targets.
* **iPad held sideways:** the map is a diamond that leaves its corners free, so the interface moves
  into them: your name and HP / End / Mana sit top middle, the bag is always out in the top left (Backpack / Gear tabs, gold, Sort, Guide, Swap;
  tap the open tab to fold it away), a live minimap sits bottom left (tap it for the Map panel), Hero,
  Chat, Map, zoom and Settings are buttons along the top right (no ⋯ menu) above eight lines of chat, and
  the spell bar is a two-row block in the bottom right instead of a strip across the map. Game windows
  (the skill tree) open clear of the bag (`mobile_set_inset_left`). Upright, an iPad looks like a phone.
* **Respell macros** fill the spell bar's sixth column on every page (Respell Other on top, Respell
  Self below): **Respell Self** casts Bless, Protect, Enhance, Haste and Magic Shield on
  you, **Respell Other** casts Bless, Protect and Enhance on your target, skipping spells you don't
  know. With the Book of the Bishop on (Bless casts Protect and Enhance too) both leave those two out:
  the client can't recognise the book, so it notices when a Bless on you also refreshes Protect or
  Enhance, and remembers that until your gear changes. The server keeps one pending skill per character, so `macro_tick()` in `mobile_ui.c` sends
  the next cast only after the last one's Skill Exhaustion has come and gone (or 2.5 s passed
  without it: the cast failed).
* Shops, graves, the depot and the blacksmith open in a native **Shop** panel (buy / take, sell or put away from the
  backpack beside it, depot pages; the blacksmith's anvil, its buttons and how it works, a backpack tap
  handing an item over: `smith_put()` in `mobile_ui.c`); closing the panel closes the game's window.
* Looking at an item (🔍 on the map, in the bag, gear, shop or depot) shows its description on an
  **item card** on the main screen (tap to close) instead of only in chat. The server sends it as
  chat lines, so the app catches the lines that arrive right after the 🔍; they stay in the Chat
  panel but not in the three-line chat on the map.
* The **Chat** panel has tabs: All, Shout, Local, Group, and one per player you send a tell to or
  get one from (✕ closes it; a new tell opens it again). A dot marks a tab with new lines. What
  you type goes to the tab's channel (`/shout`, `/gtell`, `/tell name` are added for you); a line
  starting with `/` or `#` is sent as it is. Lines are sorted by the server's wording ("tells you",
  "group-tells", "shouts", `Name: "..."`). **👥 Online** lists who is on (`/who`) and your group
  (`/group`), read quietly so the replies don't fill the chat, with ✉︎ to tell someone and ➕ / ➖
  to add them to your group or take them out.
* **📖 Guide** in the Bag opens the **Gear Guide**: weapons (each type), armor, belts, rings (each
  gem) and tarot cards, from the server's own `/weapon`, `/armor`, `/belt`, `/ring` and `/tarot`
  lists, sent quietly and drawn as tables. Requirements you meet with your base values (what the
  server checks) are green, the rest red, and rows you can wear are marked. Pages are kept between
  runs and asked for again once a run (↻ to ask now).
* The message of the day, the new player notice, the tutorials and books open in a native **Notice**
  panel (OK / Tutorial / Skip, page Back / Next).
* Using a waypoint opens a native **Waypoints** panel: every waypoint with its picture, the found
  ones lit; tap one to travel, hold for where it goes.
* **Load from Files / Save to Files**: character files (`.moa`) are picked from and saved to
  wherever the player chooses in the Files app (iCloud Drive, On My iPhone, a USB drive...), not
  kept inside the app. They work with the Windows, Linux and browser clients.
* **Characters** on the login screen: every character that logs in is also kept inside the app
  (Application Support/`characters`, one bundle each), so the login screen can switch between
  them, with their settings, without the Files app (launcher.c, the in-app character library).
* Screenshots (Settings ▸ Screenshot) open the share sheet: Save Image, Save to Files, ...
* Settings (`TLG.dat`) and the unique ID are kept in the app's Application Support folder.
* The screen stays on while playing; game sounds follow the silent switch and mix with music.
* When a game ends (tavern), the app returns to the login screen.

## Leaving the app and the connection

* **Swiping away briefly**: the app asks iOS for background time (iOS grants about 30 seconds).
  The game keeps running (without drawing) and stays connected.
* **Longer**: iOS suspends the app. The game server logs a silent character out after 60 seconds
  without the client's heartbeat. When the app comes back and the connection is gone (or the server
  logged the character out for being idle while the app was away), the app **logs in again by
  itself** and carries on; a banner shows "Reconnecting…" with a *Back to login* button.
* The same happens when the connection drops for other reasons (mobile data, changing Wi-Fi).

So there's no limit to how long the player can be away, but after about 90 seconds the character
has been logged out in the meantime (outside a tavern it leaves with a lag scroll, like any idle
logout) and the app's re-login brings it back.

## Code

| File | |
|---|---|
| `../ios.c` | iOS platform layer: entry point, paths, non-blocking IPv6-capable connect, background state, C↔Swift calls |
| `../platform.h` | `TLG_APP` (iOS and the Android app in `../android`): the `app_*` functions both apps provide |
| `../socket.c` | `TLG_APP`: reconnect instead of quitting (`so_session_check`), notices server-closed connections |
| `../mobile.c`, `../mobile_ui.c` | the touch layout and its state/actions, shared with the browser build (`TLG_TOUCH`) |
| `TheLastGate/Bridge.swift` | the `tlg_ui_*` functions ios.c calls, overlay on SDL's window, map touches, background time, Files pickers, sprites |
| `TheLastGate/GameModel.swift` | reads `ui_state()` / `ui_log()` / `web_login_state()`, sends actions |
| `TheLastGate/GameView.swift`, `Sheets.swift`, `LoginView.swift` | the interface |

The Android app (`../android`) is a port of this one: when you change the interface here, make the same
change in its Kotlin files, which follow these files' structure and names.

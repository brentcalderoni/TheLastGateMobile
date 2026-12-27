# The Last Gate in the browser

The client compiled to WebAssembly, plus a small Node server that hosts it.

```
browser (index.html + index.wasm)  --WebSocket /ws-->  web/server.js  --TCP-->  game server :5555
```

Browsers can't open raw TCP connections, so `server.js` bridges the page's WebSocket
to the game server. It only ever connects to the configured game server.

## Build

Needs the Emscripten SDK (once):

    git clone https://github.com/emscripten-core/emsdk.git ~/emsdk
    cd ~/emsdk && ./emsdk install latest && ./emsdk activate latest

Then:

    source ~/emsdk/emsdk_env.sh
    cd Source/Client
    make -f Makefile.web

This produces `web/dist/` (`index.html`, `.js`, `.wasm`, `.data` with all game data,
plus gzipped copies, about 18MB to download).

**Game data:** the graphics (`gx00`, `gfx/`) and sounds (`sfx/`) are by default the set the live server's
Windows client ships (`Resources/Server Files`); `make -f Makefile.web GAME_DATA=vanilla` takes the ones
that came with this source (`Resources/Packaged Files`) instead, as `TLG_GAME_DATA=vanilla` does for iOS.

## Run

    node web/server.js                       # http://localhost:8080/

Options: `--port 8080`, `--host 0.0.0.0`, `--game-host tlg.abyss.codes`, `--game-port 5555`,
`--fallback-host thelastgate.ddns.net` (tried if the game host is unreachable; `''` to disable),
`--max-clients 50`, `--root web/dist`, `--allow-dev`. Node 18+, no npm packages.

**Dev server:** the login screen's **Server** choice is *Prod* (the game host above) or *Dev*, with a box
for an IP or domain (`host` or `host:port`, port 5555 if left out); the address is kept for next time.
In the browser the page's own server makes that connection, so it does so only when started with
`--allow-dev`, and only for its own page. Leave it off on a public server: it would let anyone reach any
host through it. The desktop app allows it (its server only listens on 127.0.0.1).

For use over the internet, put it behind HTTPS (e.g. a reverse proxy such as Caddy or nginx);
the page connects with `wss://` automatically when loaded over HTTPS.

## In the browser

* The login screen is the same as on Windows/Linux.
* **Save** downloads `<account>.moa`; **Load** opens the browser's file picker. The files work
  in the Windows and Linux clients too.
* Settings (`TLG.dat`) are kept in the browser's storage for that site.
* The game scales to the browser window; **Fullscreen** makes the page fullscreen.
* F9 downloads a screenshot.
* Browsers reserve some Ctrl shortcuts (Ctrl+W, Ctrl+T, Ctrl+N). Use **Alt** instead of Ctrl for
  the spell/skill keys; the game treats them the same. Leaving the page mid-game asks first.

## The interface

The page uses the same interface as the iPad app, on desktops as well as phones and tablets
(`?classic=1` brings back the original game screen; **Settings → Classic layout** switches for this visit;
`?acts=0` leaves out the Select / Use / Attack buttons, as the desktop app does):

* The map fills the window. Vitals, buffs, target and the item in hand are top left; the toolbar
  (Bag, Hero, Map (shows or hides the map bottom left), Fightback, Spell ignore, Settings, Fullscreen) and the chat are top right;
  Select / Use / Attack on the right; one row of spell buttons and macros along the bottom.
* **Chat** has tabs: All, Shout, Local, Group, one per person you whisper with (click a name
  in chat to open one) and Online. A dot marks unread lines. Typing while playing goes straight
  into the chat box; **Enter** sends (to the open tab: `/shout`, `/gtell`, `/tell name` are added
  for you), **↑ / ↓** bring back what you sent, **Tab** changes tab, **Esc** leaves the box.
* **Every panel moves and resizes:** drag the nine dots top left to move it, the bottom-left corner
  to resize it (double click either: back to its own place / size; **Settings → Reset panel layout**
  for all). Panels that pop up (Bag, Hero, Settings, the shop, notices, waypoints, the look and item
  cards) open where you last put them; any number can be open at once, and each closes only with
  its ✕ (or when the game closes its window, e.g. walking away from a shop). Placements are kept in
  the browser. The spell bar lays its buttons out to its size: thin and tall stacks them in a column,
  and when it is big enough every spell page shows at once. **Settings → Movable game area** gives the
  playfield itself the same dots and corner. Phone-sized windows keep the fixed layout,
  as in the apps: the newest chat lines top right (tap them for the whole chat), the panels in the ⋯ menu
  in that corner, notices above the spell bar.
* Looking at something, clicking a shopkeeper, notices and waypoints open panels: an item card
  with what you can do with it, the shop, the depot, notes and waypoints. Bag and Hero
  (Stats, Combat, Quests) open the same way.
* Mouse: click to walk / act, right click to look, Shift/Ctrl/Alt-click as in the classic game,
  the wheel zooms. In the bag and on spell buttons, right click opens a menu of everything you
  can do; Shift-click does the bigger action (buy ten, raise ten).
* Keys: the spell keys `1-5 Q-T A-G Z-B` with **Alt** (or Ctrl), F1–F10 as in the game. **Ctrl** (or Alt) + `` ` ``,
  the key left of 1, swaps gear sets, as Insert does.
* On a Mac, **Cmd** works as Ctrl: Cmd-click attacks (Ctrl-click is the Mac's right click), Cmd + a spell key
  casts. Outside fullscreen the browser keeps Cmd+1–5 (tabs), Cmd+W, Cmd+Q and Cmd+T: use Ctrl or Option
  for those. In fullscreen (**Full**), Chrome and Edge hand them to the game (Keyboard Lock).
* Touch: tap to walk, pinch to zoom, long-press for the menu, **drag** Select / Use / Attack onto
  the map (Attack becomes **Give** while you hold an item).
* **Settings → Interface size** makes everything larger or smaller; chat text has its own size.
* In a wide window, the backpack and gear stay out top left with the vitals beside them, as on an
  iPad held sideways (each box folds away from its title; **Settings → Backpack and gear always out**
  turns it off). A panel opens over them; the Bag button goes away.
* Unread chat tabs get a dot in their channel's chat color (shouts, tells, group), and a red one on Group for a
  group invite. **Settings → Chat**: **Notify me of tells** shows a tell as a browser notification
  while the page is hidden (the browser asks once); **Auto accept group invites** adds the inviter back.
* **Settings → Buff gear**: respell macros swap to a saved gear set to cast buffs, and
  back afterwards, as in the mobile apps.

Code: `mobile.c` (map view, touch input, game windows), `mobile_ui.c` (state and
actions for the interface), `web/mobile-ui.js` + `web/mobile-ui.css` (the interface).
`make -f Makefile.web EXTRA_LDFLAGS="-sASSERTIONS=2 -g"` builds a debug version.

## Desktop app

`electron/` wraps this client in a desktop app for macOS, Windows and Linux. It runs `server.js` on the
player's own computer, and its build leaves out the map extras and hides the Select /
Use / Attack buttons (`?acts=0`); see `electron/README.md`.

## iOS app

`ios/` is a native iPhone/iPad app built from the same C sources, with the touch interface
in SwiftUI instead of HTML; see `ios/README.md`.

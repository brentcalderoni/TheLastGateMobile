The Last Gate: mobile and desktop clients
==================================================================================

<p align="center">
  <img src="docs/screenshots/android-hud.png" alt="The game on an Android phone" height="460">
  &nbsp;
  <img src="docs/screenshots/desktop-main.png" alt="The desktop app on macOS" height="460">
</p>

A client for [The Last Gate](https://github.com/ZarroTsu/TheLastGate), a modified Mercenaries of
Astonia v2, for phones, tablets, the browser and the desktop. It plays on the same server as the
Windows client, with the same characters and rules, behind a new interface built around the map.

This repository holds only the clients. The game server and the original Windows client are in
[ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate), and these clients keep to its
protocol and rules.

* [Getting the client](#getting-the-client)
* [Logging in](#logging-in)
* [Playing on a phone](#playing-on-a-phone)
* [Playing on a tablet held sideways](#playing-on-a-tablet-held-sideways)
* [Playing on the desktop and in the browser](#playing-on-the-desktop-and-in-the-browser)
* [How it differs from the server repo's client](#how-it-differs-from-the-server-repos-client)
* [Building from source](#building-from-source)

---

Getting the client
==================================================================================

| Platform | Get it |
| --- | --- |
| **Android** phones and tablets | `TheLastGate-<version>-android.apk` from the [latest release](../../releases). Allow installs from your browser or file manager when Android asks. |
| **macOS** (Apple Silicon and Intel) | `…-mac-arm64.dmg` or `…-mac-x64.dmg` from the [releases](../../releases). Signed and notarized, so it opens without a warning. |
| **Windows** | `…-windows-setup.exe` from the [releases](../../releases). Until the installer is code-signed, SmartScreen may say "Windows protected your PC": choose **More info → Run anyway**. |
| **Linux** | `…-linux.AppImage` from the [releases](../../releases). Make it executable (`chmod +x`) and run it. |
| **iPhone and iPad** | Build it with Xcode: see [`Source/Client/ios`](Source/Client/ios/README.md). |
| **Browser** | Host the WebAssembly build with the small Node server in [`Source/Client/web`](Source/Client/web/README.md). |

Each of these is the same C game client (`Source/Client/*.c`) underneath, so character files
(`.moa`) move freely between them and the Windows client.

---

Logging in
==================================================================================

<p align="center">
  <img src="docs/screenshots/android-login.png" alt="The login screen on Android" height="520">
  &nbsp;
  <img src="docs/screenshots/desktop-login.png" alt="The login screen in the desktop app" height="520">
</p>

The login screen is the Windows client's **Game Setup** dialog, laid out as a form. The phone app is
on the left and the desktop app on the right.

**To make a new character:**

1. Tap **New account**.
2. Leave **Character name** and **Password** blank: the server picks a name for you.
   Or fill them in to choose your own.
3. Pick a **Game mode** (Normal or Hard mode), a **Season** (Legacy or Current), a **Class**
   (Templar, Mercenary or Harakim) and a **Body**. The box under the form describes the class you
   picked.
4. Press **Start**. The status box shows what the server says.

The client remembers the account you last played and fills it in the next time.

**To keep a character safe or move it to another device**, use **Save to Files** (**Save** on the
desktop). It writes the character as a `.moa` file, which the Windows client can use too. **Load from
Files** (**Load**) opens one. **Save bundle** and **Load bundle** do the same for a character together
with its settings (volume and macros).

**Other options on this screen:**

* **Server**: *Prod* is the live server. *Dev* takes an address of your own, for testing.
* **Settings** and **Display**: sound, shadows, dark interface, names, health bars, health in %,
  hide walls and base values. You can change all of these in the game too.
* **Use default quest data**, **Import / Export quest data**: the quest locations behind the Quests
  tab's guide (see [Character](#character)).

---

Playing on a phone
==================================================================================

The iPhone and Android apps are the same, screen for screen.

<p align="center">
  <img src="docs/screenshots/android-hud.png" alt="The main screen" height="520">
  &nbsp;
  <img src="docs/screenshots/android-menu.png" alt="The menu, open" height="520">
</p>

The map fills the screen and everything else sits around its edges:

| Where | What |
| --- | --- |
| Top left | **Vitals**: your name and rank, HP / End / Mana, a bar toward your next rank, weapon value (WV), armor value (AV) and the exp you still need. Your buffs appear below, each in a ring that runs down as it wears off. |
| Below the vitals | Your **spell target** (✕ clears it) and the **item in your hand**. |
| Top right | The **chat box**, as tall as the vitals: the newest lines. Tap it to open Chat. The **⋯** in its corner opens the menu in its place: 🎒 Bag · 📜 Character · 💬 Chat · 🗺️ Map · ⚔️ Fightback · 🔮 Ignore spells · ⚙️ Settings. |
| Right edge | The **Select**, **Use** and **Attack** buttons. |
| Bottom | The **spell bar**, with the respell macros in its last column. |

Messages from the server (level ups, quest messages) pop up briefly above the spell bar, and the exp you
earn floats up over your head.

### Moving and acting

* **Tap** the ground to walk there.
* **Pinch** to zoom.
* **Hold** on the map to get a **ring of choices** around your finger. The aim sits a little above
  your finger so your hand doesn't hide it: a red box marks a character, a blue one an item. Slide
  onto a choice and let go, or let go anywhere else to cancel.

| You hold on | The ring offers |
| --- | --- |
| Someone | ⚔️ attack (🎁 give, if you hold an item) · 👁️ look · 🎯 make them your spell target |
| Yourself | 👁️ look · 🎯 target yourself |
| An item | ⚙️ use it, or ✋ pick it up · 🔍 look at it |
| The ground | 🚶 walk · ⤵️ face this way · ⬇️ drop what you hold |

### Select, Use and Attack

These buttons are the Windows client's Alt-, Shift- and Ctrl-clicks:

* **Drag** a button onto the map and let go. A label shows what letting go will do, for example
  "⚔️ Attack Goblin", "✋ Pick up" or "⬇️ Drop here".
  * **🎯 Select** makes someone your spell target.
  * **✋ Use** uses or picks up an item, or drops what you're holding.
  * **⚔️ Attack** attacks. While you hold an item it becomes **🎁 Give**.
* **Tap Select** to target the nearest enemy. Tap again for the next one.
* **Triple-tap Attack** to turn it into **💥 Blast**, and **triple-tap Use** to turn it into
  **⭐ Pent** (walk to the nearest unlit pentagram and use it). Triple-tap again to switch back.

### The spell bar

* **Tap** a button to cast it on your spell target. **Hold** it for more choices.
* ▲ / ▼ flips between the two pages. Each button shows its desktop key (1–5, Q–T, A–G, Z–B).
* **To put a skill on a button**, hold its name in Character and pick 📖. **To put an item on a
  button**, hold it in the Bag and pick 📌 on its card. The spell bar pops up: tap the button you want.
* **Respell Other** casts Bless, Protect and Enhance on your target. **Respell Self** casts Bless,
  Protect, Enhance, Haste and Magic Shield on you. Spells you don't know are skipped, and each cast
  waits for the previous one to go off. You can edit both in Settings.
* If you know Ghost Companion or Shadow Copy, a third page holds commands for your companion.

### Panels

Panels slide in from the right. Close one with ✕, a tap outside it or, on Android, **Back**.

<p align="center">
  <img src="docs/screenshots/android-bag.png" alt="Bag" height="460">
  &nbsp;
  <img src="docs/screenshots/android-hero.png" alt="Character" height="460">
  &nbsp;
  <img src="docs/screenshots/android-chat.png" alt="Chat" height="460">
</p>

#### Bag

Your gold (with buttons to take 100, 1,000 or 10,000 out as coins), casino tokens, equipment laid
out like the desktop's, and the backpack.

* **Tap** an item to use it. With something in your hand, tap a slot to put it there.
* **Hold** an item: a ring fills around the slot. At half the item's **card** opens; keep holding
  and the item goes into your hand.
* An item's card offers the less common actions for it: ✂️ Split, 📌 Spell button, 🙏 Shrine,
  💰 Sell or 🏦 Store beside a shop, 🔮 Identify.
* **📖 Guide** opens the **Gear Guide**, which shows tables of every weapon, armor, belt, ring and tarot
  card, marked green where you meet the requirements. **⇄ Swap set** switches gear sets and **↕ Sort**
  tidies the backpack.

#### Character

* **Stats**: spend points with **+ / −** (hold for ×10), then **Apply**. Tap an attribute for its
  description. Tap a skill to use it, or hold it to describe it or put it on a spell button.
  **Skill tree** opens your class tree once you have points for it.
* **Combat**: the server's detailed numbers, including damage, crit, speeds, damage reduction,
  regeneration and the figures for each of your skills.
* **Quests**: your Black Stronghold and contract points, the contract you hold, season challenges,
  and the quests you haven't done yet, grouped by rank, with where to find them and what they give.
* **Poles** and **Shrines**: the exp poles (and, for a Seyan'du, the Shrines of Kwai) you've reached.
  You can record where they are and track your way to them.

#### Chat

Tabs for **All**, **Shout**, **Local**, **Group** and one for each player you whisper with. A dot marks
unread lines. What you type goes to the open tab's channel, so the app adds `/shout`, `/gtell` or
`/tell name` for you. Lines that start with `/` or `#` are sent as they are. **👥 Online** shows
who's on and lets you build your group.

#### Other panels

These open by themselves when the game calls for them:

* **Look**: someone's portrait, rank, health and gear.
* **Shop / grave / depot / blacksmith**: shown with your backpack beside them.
* **Casino**: the dealer's games drawn as a table, with the move the odds favour lit up.
* **Notices**: the message of the day, tutorials and books.
* **Waypoints**: every waypoint, with the ones you've found lit.
* **Skill tree**: drawn as a tree.

The full tour of every panel and gesture is in the
[mobile guide](Source/Client/MOBILE_GUIDE.md).

### Leaving and coming back

Switching away for a moment keeps you in the game. After a longer break the server logs an idle
character out, and when you come back the app **logs in again by itself** ("Reconnecting…").
It does the same when the connection drops, for example when you move between Wi-Fi and mobile data.

---

Playing on a tablet held sideways
==================================================================================

An iPad or Android tablet held sideways has room to spare around the map's diamond, so the
interface moves into the corners. The desktop app below shows the same layout:

* **Top left**: the backpack and gear are always out. Tap a box's title to fold it away.
* **Top middle**: vitals.
* **Top right**: buttons for each panel instead of the ⋯ menu, with eight lines of chat below them.
* **Bottom left**: a live minimap.
* **Bottom right**: the action buttons and a two-row spell bar.

**Touchpad mode** (Settings ▸ Controls) adds a laptop-style touchpad and **Shift / Ctrl / Alt** keys,
so you can play with a cursor as on the desktop. Held upright, a tablet looks like a phone.

---

Playing on the desktop and in the browser
==================================================================================

The desktop app (macOS, Windows, Linux) and the browser use the tablet layout, and add a mouse and
keyboard.

<p align="center">
  <img src="docs/screenshots/desktop-panels.png" alt="The desktop app with the Character panel and an item card open" width="900">
</p>

**Mouse**

* **Click** to walk or act, and **right-click** to look.
* **Shift-click** uses or takes, **Ctrl-click** attacks or gives, and **Alt-click** selects, as in the
  classic game. The wheel zooms.
* In the bag and on spell buttons, **right-click** opens a menu of everything you can do. The picture
  above shows the card for a healing potion. **Shift-click** does the bigger action (buy ten, raise ten).
* The desktop app has no Select / Use / Attack buttons: the mouse does their job. The browser has them
  for touch screens.

**Keyboard**

* Spell keys `1–5 Q–T A–G Z–B` with **Alt** or **Ctrl** (on a Mac, **Cmd** works too).
* **F1–F10** work as in the classic game: F1–F3 speed, F4 health in %, F5 base values, F6 hide walls,
  F7 names, F8 health bars, and F9 for a screenshot.
* Typing goes straight into the chat box. **Enter** sends, **↑ / ↓** bring back what you sent,
  **Tab** changes the chat tab and **Esc** leaves the box.

**Arranging the screen**

* **Every panel moves and resizes.** Drag the dots in its top-left corner to move it, or the
  bottom-left corner to resize it. Double-click either to put it back. **Settings → Reset panel
  layout** puts every panel back.
* Any number of panels can be open at once, and each reopens where you last left it.
* The spell bar lays itself out to fit its size: a tall, thin one stacks into a column, and a big one
  shows every page at once.
* **Settings → Interface size** scales everything up or down, and chat text has its own size.
* **Settings → Classic layout** brings back the original game screen for this session (see below).

In the browser, Ctrl+W, Ctrl+T and Ctrl+N belong to the browser, so use **Alt** for those spell keys.
The desktop app passes every shortcut to the game.

---

How it differs from the server repo's client
==================================================================================

<p align="center">
  <img src="docs/screenshots/classic-layout.jpg" alt="The classic game screen, as the Windows client draws it" width="900">
  <br><em>The classic screen: what the Windows client in ZarroTsu/TheLastGate shows. These clients can switch to it too.</em>
</p>

The client in [ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate) is the original
Windows program, built with Borland C and DirectDraw. It draws one fixed 1280×720 screen: stats and
skills top left, the backpack and gear across the top, chat top right, the spell keys and option
buttons bottom right, and the map in the middle. These clients talk to the same server in the same
protocol, but change how you play:

| | Server repo's client | These clients |
| --- | --- | --- |
| **Platforms** | Windows | iPhone, iPad, Android, browser, and a desktop app for macOS, Windows and Linux |
| **Screen** | One fixed 1280×720 layout, windowed or fullscreen | The map fills the screen, with panels around it that fit the device. On the desktop every panel moves and resizes. The classic screen is still one setting away. |
| **Input** | Mouse with Shift / Ctrl / Alt, and keyboard | Touch (hold-ring, drag-to-act buttons, pinch zoom), or the same mouse and keyboard on the desktop, plus right-click menus |
| **Login** | Game Setup dialog | The same fields as a form. The server picks a name if you leave it blank. |
| **Items** | Click the item and read its description in chat | Item cards with every action for that slot. Hold or right-click to open one. |
| **Shops, depot, blacksmith, casino** | Windows drawn inside the game screen; the casino is played by typing to the dealer | Their own panels, beside your backpack. The casino panel speaks to the dealer for you and draws the table. |
| **Character** | Skill list and **List Skills / Offenses / Defenses** text in chat | **Stats**, **Combat**, **Quests**, **Poles** and **Shrines** tabs, a drawn skill tree and a Gear Guide |
| **Chat** | One log | Tabs for Shout, Local, Group and each whisper, unread dots, and an Online list for building your group |
| **Spells** | 20 key slots | The same 20 slots as tappable buttons, plus respell macros and an optional buff gear set |
| **Connection drops** | You log in again yourself | Logs in again by itself |
| **Character files** | `.moa` | The same `.moa`, loaded and saved from the device's files or iCloud / Google Drive, plus bundles that include settings |

**What stays the same:** the server, the game's rules, numbers and odds, chat commands (`/…` and
`#…`), and your characters. These clients follow the server: they never change the protocol or
the game from their side.

---

Building from source
==================================================================================

| Platform | What it is | How to build |
| --- | --- | --- |
| **iPhone and iPad** | SDL2 with Metal, and a SwiftUI interface | [`Source/Client/ios`](Source/Client/ios/README.md) |
| **Android** | SDL2 with OpenGL ES, and a Jetpack Compose interface that matches the iOS app | [`Source/Client/android`](Source/Client/android/README.md) |
| **Browser** | The client compiled to WebAssembly, with a small Node server that bridges the page's WebSocket to the game server | [`Source/Client/web`](Source/Client/web/README.md) |
| **Desktop (macOS, Windows, Linux)** | An Electron app around the browser client | [`Source/Client/web/electron`](Source/Client/web/electron/README.md) |
| **Linux (native)** | An SDL2 build of the client | [`Source/Client/README.MD`](Source/Client/README.MD) |

The GitHub workflows in `.github/workflows` build the Android, macOS, Windows and Linux releases.

Original work
==================================================================================

Based on [ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate), which was pulled from
[openMerc](https://github.com/dylanyaga/openMerc) by dylanyaga.

This repository is based on the Mercenaries of Astonia engine by Daniel Brockhaus:
http://www.brockhaus.org/merc2.html

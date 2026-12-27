# Playing The Last Gate on iPhone, iPad and Android

A guide to the mobile apps' touch interface. The iPhone and Android phone apps are the same screen
for screen; an iPad or Android tablet held sideways gets a roomier layout (see
[Tablets held sideways](#tablets-held-sideways-ipad-and-android)).

---

## Logging in

The login screen is the desktop's Game Setup, laid out for touch (on a tablet held sideways, in two
columns so it all fits).

* **Account**: the account this device last played. **New account** starts a fresh one.
* **Character name**, **Password**, **Description** (new characters).
* **Game mode** (Normal / Hard mode), **Season** (Legacy / Current), **Class** (Templar, Mercenary,
  Harakim), **Body**.
* **Settings**: sound effects, shadows, dark interface. **Display**: the in-game display switches as
  they'll be when you start (names, health bars, health in %, hide walls, base values).
* **Characters** (at the top) lists every character that has logged in on this device (in the
  browser: this browser), with its class. Tap one to put it on the form, with its settings (volume,
  macros), the way Load bundle does; the one on the form is kept
  first, so switching loses nothing. A character is kept when it logs in and before Load, Load
  bundle or New account replaces it. ✕ / the bin removes this device's copy only.
* **Start** logs in. The status box below shows what the server says.
* **Load from Files / Save to Files**: character files (`.moa`). Pick them from or save them to
  anywhere (iCloud Drive / Google Drive, Downloads, a USB drive...). They work in the Windows, Linux
  and browser clients too.
* **Discord** opens the game's Discord.

---

## The main screen (phones)

The map fills the screen. Around it:

| Where | What |
|---|---|
| Top left | **Vitals**: your name and rank, HP / End / Mana bars, a thin bar toward your next rank, **WV** (weapon value), **AV** (armor value) and the exp still needed for the next rank. Your buffs below, each in a ring that runs out with it (green → yellow → orange → red). |
| Below the vitals | **Chips**: 🎯 your spell target (✕ clears it) and 🖐 the item in your hand. |
| Top right | The **chat box**, as tall as the vitals: the newest lines, the oldest fading out at the top. Tap it for the Chat panel. The **⋯** in its corner opens the menu; a dot there means unread chat. |
| Right edge | **Select / Use / Attack** action buttons |
| Bottom | **Spell bar** (one row in landscape, a block of two rows upright) |

Notices from the server (level ups, quest messages and the like) pop up briefly above the spell bar,
left of the action buttons, instead of scrolling past in the chat. Experience you earn floats up over your head.

### Moving and looking around

* **Tap** the ground to walk there.
* **Pinch** to zoom the map.
* **Hold** the ground, someone or an item for a ring of choices around your finger (below).

### Holding on the map: the ring

Holding on the map aims a little **above your finger**, so your hand doesn't hide what you're
pointing at. A box shows the tile; a **red** box marks whoever is there, a **blue** one the item.
Slide to move the aim. Rest a moment and the ring opens and **locks** the target, so it stays put
even if you're walking. Slide onto a choice and let go; let go anywhere else (or before the ring
opens) to cancel.

| On | Choices |
|---|---|
| Someone | ⚔️ attack (🎁 give, if you hold an item) · 👁️ look · 🎯 make them your spell target (🚫 clear it) |
| Yourself | 👁️ look at yourself · 🎯 target yourself |
| An item | ⚙️ use it, or ✋ pick it up (🔄 swap with what you hold) · 🔍 look at it |
| Empty ground | 🚶 walk here · ⤵️ face this way · ⬇️ drop what you hold here |

### Select / Use / Attack

The desktop's Alt-, Shift- and Ctrl-clicks, by dragging:

* **Drag** a button from the right edge onto the map and let go. Like holding, it aims a little
  above your finger, and a label says what letting go will do ("⚔️ Attack Goblin", "✋ Pick up",
  "⬇️ Drop here"...). A tick of haptic feedback marks each new target.
  * **🎯 Select**: make someone your spell target (or clear it).
  * **✋ Use**: use or pick up an item, or drop what you hold.
  * **⚔️ Attack**: attack someone. It becomes **🎁 Give** while you hold an item.
* **Tap Select** to target the nearest enemy; tap again for the next one. Players, no-fight tiles
  and dying characters are skipped.
* **Triple-tap Attack** to turn it into a **💥 Blast** button: tap it to Blast your target, or drag
  it onto someone. Triple-tap again for Attack.
* **Triple-tap Use** to turn it into a **⭐ Pent** button: tap it to walk to the nearest unlit
  pentagram and use it. Triple-tap again for Use.

Both switches are remembered.

### Spell bar

Twenty spell buttons on two pages (▲ / ▼ to flip), each showing its key (1–5, Q–T, A–G, Z–B).

* **Tap** a button to cast it on your spell target.
* **Hold** it: ✨ cast, 📌 put whatever you've picked onto this button.
* A button set to a **bag or gear slot** shows the item in it now, with its stack size.
* **Putting something on a button**: in Character, hold a skill's name and pick 📖; or in the Bag,
  hold an item and pick 📌 Spell button on its card. The whole spell bar pops up; tap a button to put
  it there, tap outside to cancel.

**Macros** fill the sixth column of every page, two per page:

* **Respell Other** casts Bless, Protect and Enhance on your target.
* **Respell Self** casts Bless, Protect, Enhance, Haste and Magic Shield on you.
* Spells you don't know are skipped. If you wear the Book of the Bishop (Bless also gives Protect and
  Enhance), the macros notice and leave those two out.
* Each cast waits for the last one to go off, and one that loses focus is cast again.
* Edit them in Settings (below).

**Ghost Companion / Shadow Copy**: if you know either, a third page of companion commands appears:
Transfer (asks first), Follow, Wait, Stop, Attack (your target), Defense, Passive, Offense, Status,
and Summon (hold Summon to select your companion). The companion macros (Respell Summon, Heal Summon)
are on that page.

### The ⋯ menu

It takes the chat box's place while it's open, with a ✕ where the ⋯ was.

| | |
|---|---|
| 🎒 | Bag |
| 📜 | Character (Hero) |
| 💬 | Chat |
| 🗺️ | Map |
| ⚔️ | **Fightback** on / off (`/fightback`) |
| 🔮 | **Ignore spells** on / off (`/spellignore`) |
| ⚙️ | Settings |
| ✕ | Close the open game window |

The server doesn't tell the app whether Fightback and Ignore spells are on, so their buttons light
up once you've tapped one and the server's reply says which (it's also in chat). They start unlit
each time you log in.

A tap anywhere outside an open panel or the menu closes it (and does nothing else).

---

## Panels

Panels slide in from the right. ✕ (or a tap outside, or Android's Back) closes them.

### Bag

* **Gold**, and buttons to take 100 / 1,000 / 10,000 out as coins.
* **🎟️ Casino tokens** and **🎰 Casino** (buy your first tokens there). Docked on a tablet
  held sideways, the 🎟️ count in the bag's header opens it.
* **Equipment**, laid out like the desktop's, with **📖 Guide** (the Gear Guide) and **⇄ Swap set**.
* **Backpack**, with **↕ Sort**.
* **🗑️ Destroy item in hand** (asks first) while you hold something.

Item slots, everywhere (bag, gear, shops, depot):

* **Tap**: use the item. With something in your hand, put it here instead (swapping).
* **Hold**: a ring fills around the slot. At **half** the item's **card** opens; **keep holding** and
  the item goes into your hand (or comes off, for gear). With something in hand, a full hold uses
  the held item on this one. Slide away to cancel.
* A red ✕ on a gear slot means what you're holding can't go there.

### Item cards

Looking at an item shows its description on a card on the main screen (beside an open panel when
there's room). Tap it to close. The card also offers what's rarer to do with that slot:

* Bag items: **✂️ Split** (or **💰 Sell** in a shop), **📌 Spell button**, **🙏 Shrine** (facing the gods' shrine).
* Gear: **📌 Spell button**.
* Shop wares: **🪙 Buy**, **🔟 Buy ten**; loot: **✋ Take**; depot: **✋ Take**; your backpack beside a
  shop: **💰 Sell** / **🏦 Store**.
* Selling a lot at once: in a shop, press **✓** beside *Backpack*, tap everything you want to sell, then **💰 Sell**.
  The items go one by one; what the shopkeeper won't buy goes back to its slot. **⏹ Stop** ends it early.
* Holding an item and knowing Identify: **🔮 Identify** casts it on the held item and shows the result.

### Character

Three tabs:

* **Stats**
  * Points to spend and **Apply**.
  * Your rank with a bar toward the next.
  * Pentagram progress while you're in the pents.
  * Weapon / armor / exp, and **Skill tree** (once the character has tree points; a dot: points to spend).
  * **Attributes**: tap a name for its description (in chat). Use **+ / −** to raise; hold them for ×10.
  * **Skills & spells**: tap a name to use it, hold it for ✨ use / 📖 describe and put on a spell button.
  * With "Show base values" on, a blue column shows what you raised each one to, before gear and buffs.
  * A gold **+n** after a name is what greater scrolls added to it; a line under the attributes counts
    the greater scrolls you've used (attribute: of 10; skill: of one per skill you know).
* **Combat**: the server's detailed stat page, the desktop's Offense / Defense views on one page.
  Tap a stat for what it means. It covers:
  * **General**: Cooldown Duration, Spell Aptitude, Spell Bonus (Skill Bonus with some cards), Spell
    Multiplier, Base Action Speed, Hit Score, Parry Score.
  * **Offense**: Damage Multiplier, Est. Melee DPS, Est. Melee Hit Damage, Critical Multiplier and
    Chance, ceiling and floor damage, Attack Speed, Cast Speed, Thorns, Mana Cost Multiplier, AoE Bonus.
  * **Defense**: Damage Reduction, Effective Hitpoints, HP / End / Mana regeneration, effective
    Immunity and Resistance, Movement Speed, Buffing Aptitude Bonus, Underwater Degen.
  * **Your skills & spells**: damage, effect, duration and cooldown numbers for the ones you know
    (Cleave, Blast, Poison / Venom, Pulse, Bless, Protect, Magic Shield / Shell, Ghost Companion...).
* **Quests**: your Black Stronghold and contract points; the contract you hold (its mission in its
  tier's color, progress and modifiers, as `#contract` gives it); on a seasonal character, the
  season's challenges (`#challenges`) with what clearing 4, 8 and 12 of them gives; then the quests
  you haven't done, grouped by rank (yours highlighted, higher ones dimmed), with where they are,
  the reward and the exp. **↻ Refresh** asks again.

### Chat

* Tabs: **All**, **Shout**, **Local**, **Group**, and one per player you tell or who tells you (✕
  closes it; a new tell opens it again). A dot marks a tab with new lines.
* What you type goes to the tab's channel (`/shout`, `/gtell` and `/tell name` are added for you).
  A line starting with `/` or `#` is sent as is.
* **👥 Online**: who's on and your group. ✉︎ to tell someone, ➕ / ➖ to add them to or take them
  out of your group.

### Map

The explored map around you. **➖ / ➕** or pinch to zoom.

### Look

Opens when you look at someone: their portrait, rank, HP / End / Mana and equipment.

### Shop, grave, depot and blacksmith

* What you can spend (money, Stronghold points, tokens, contract points or exp).
* **Shops**: tap a ware to buy it, hold to look (Buy ten is on its card). Holding an item, the shop
  says what it pays; **💰 Sell**.
* **Graves**: tap to take.
* **Bank**: stand in a bank and press **🏦 Bank** in the Bag (docked bag: under **💰 Gold**; in the browser, **🏦**),
  or type `#depot`. Elsewhere it says you're not in a bank.
  * **Characters**: every character the server counts as yours (those that share a login address with this one),
    with what each has in the bank. Tap one to open its depot; ↻ reads them again.
  * **Money**: the open character's account and what you carry. Type an amount, then **⬇ Deposit** or
    **⬆ Withdraw**; or **Deposit all** / **Withdraw all**. To move money between two characters, withdraw from
    one, tap the other and deposit.
  * **Depot**: pages 1–8 with how much each holds; tap to take, tap a backpack slot to store. **↕ Sort** sorts
    each page. To move an item to another character's depot, take it, tap that character and store it.
  * Seasons: a seasonal character can put things in an out-of-season one's depot or account but not get them back
    (the panel warns); an out-of-season character can't open a seasonal one's depot.
* Your backpack sits beside the wares, to sell or store from.
* **Blacksmith**: the anvil (Item, Stones, Look for a claystone, Result) with the buttons your stones
  allow (Grind / Hone / Sharpen or Smooth / Polish / Thicken for a whetstone; Transform, Upgrade,
  Improve) and a line saying what to do next. Tap a backpack item to hand it over (stones go on the
  Stones slot by themselves), tap an anvil slot to take it back, hold to look. **How the blacksmith
  works** explains the steps and each stone (tap it to fold it away).
* Closing the panel closes the game's window.

### Gear Guide

From **📖 Guide** in the Bag: weapons (each type), armor, belts, rings (each gem) and tarot cards, as
tables. Requirements you meet with your base values are green, the rest red, and rows you can wear
are marked. Pages are remembered; ↻ asks again.

### Notices and waypoints

* The message of the day, the new player notice, tutorials and books open in a **Notice** panel
  (OK / Tutorial / Skip, Back / Next).
* Using a waypoint opens the **Waypoints** panel: every waypoint with its picture, the found ones lit
  and listed first. Tap one to travel; ⓘ says where it goes.

### Skill tree

* **Skill tree** in the Character panel opens the **Skill Tree** panel, drawn as a tree: the class
  picture in the middle, three nodes around it and three past each of those. Allocated nodes glow,
  with their branch lit; a dashed ring is one you can allocate now; greyed ones need the node before them.
* Tap a node to read it, then **Allocate** (a point) or **De-allocate · 1000G** (once nothing past it
  is allocated; asks first). Holding a corruptor, **Use held item** corrupts the node (purple).
* With a contract tree too, **Class** and **Contract** tabs switch between them (a dot: points to spend).

### Casino

The casino's games are played by talking to **Yugi**, the dealer, so stand next to him. The
**Casino** panel says the words for you ("play blackjack", "hit", "stand"...) and draws the table
from what he says back. It opens by itself when a game starts, even one you start by typing in chat.

* **High Roller**: the dealer's three dice, the pot and the next win's multiplier. **⬆ Higher**,
  **⬇ Lower**, **💰 Cash out**.
* **Snake Eyes**: your score and the dealer's on the way to 100, this turn's total, your dice and the
  dealer's last rolls. **🎲 Roll**, **✋ End turn**.
* **Blackjack**: both hands as cards (the dealer's face-down card shows its back) with their totals.
  **Hit**, **Stand**, **Double down** (when the dealer offers it). The lit move is worked out for this
  server's rules (a win pays 3×, two of each card), not the usual basic strategy.
* A game's moves are always there, greyed out when the dealer isn't offering them, so nothing moves
  as the game goes on. The one the odds favour is lit, with why underneath (💡).
* **Stop**, top right of the table, leaves a game (asks first: the tokens on the table are lost).
* High Roller's lit move cashes out once the pot is 5× the stake, or sooner when the next guess's odds
  times its multiplier is under 1.
* When a game ends, the panel shows what you won and offers the games again.
* **Buy tokens from Kaiba**: 10 / 100 / 1,000 tokens at 10G each (stand next to Kaiba).
* If nobody answers within a few seconds, the panel says so: you're out of earshot.
* The casino's lines stay in chat as well.

### Settings

* **Movement**: Slow / Normal / Fast.
* **Display**: show names, health bars, health in %, hide walls, show base values.
* **Controls** (tablets only): touchpad mode (below).
* **Buff gear**: put on the gear set you want to cast buffs in and tap Save buff gear (it swaps to
  your other set and back, to learn what both look like). With the switch on, respell macros swap
  to it before casting Bless, Protect, Enhance, Magic Shield, Haste or Pulse, and back once the last
  one has gone off. Heal, Light and other skills are cast in whatever you have on. Kept per character.
* **Macros**: each of the six (page, top / bottom). Tap one to edit: its name, who it's cast on
  (Self, Target, Companion, the nearest Enemy) and its skills in order.
* **Game**: ✕ Close window, 📷 Screenshot (opens the share sheet), 🚪 Exit game (leaving outside a
  tavern costs health: tap Exit again to leave anyway).

---

## Tablets held sideways (iPad and Android)

An iPad, or an Android tablet (shorter side 600 dp or more), held sideways: the map is a diamond
with its corners free, so the interface moves into them. Upright, a tablet looks like a phone.

| Where | What |
|---|---|
| Top left | The **backpack**, always out: 10 × 3 slots (the rest scrolls), gold, 🗑️ (while you hold something), ↕ Sort and 💰 Gold (take some in hand, or open the bank). Below it the **gear**, as steps down the map's edge (head to cloak, then weapons and rings, then charms), with ⇄ Swap and 📖 Guide. Tap a box's title to fold it away; that's remembered. |
| Top middle | Vitals and chips |
| Top right | **Panel buttons** instead of the ⋯ menu: Hero, Chat (with a dot for unread), Map, Fightback, Spell ign., Settings. Below them, **eight lines of chat**. |
| Bottom left | A live **minimap**: tap it for the Map panel, ➖ / ➕ to zoom it |
| Bottom right | Action buttons above a two-row spell bar |

Game windows open clear of the bag.

### Touchpad mode

Settings ▸ Controls ▸ **Touchpad and Shift / Ctrl / Alt**: play like the desktop with a mouse.

* A **touchpad** sits under the chat. Slide on it to move a **cursor** over the map (faster slides
  go farther, as on a laptop). **Tap**: left click where the cursor is. **Double tap**: right click.
  The game shows the box on the tile under the cursor, as it does under your finger.
* **Shift / Ctrl / Alt** keys replace the minimap (bottom left; the minimap is under the Map button):
  * **Hold** one while you tap the pad, like holding a key on a keyboard, or
  * **Tap** it first: on for the next click ("next"), tap again to lock it on (🔒), once more for off.
  * Shift: use / take. Ctrl: attack / give. Alt: select.
* Touching the map directly still works; the cursor steps aside until you use the pad again.

---

## Leaving the app

* Switching away for a short while keeps you in the game.
* Longer, the phone suspends the app and the server logs an idle character out after about a
  minute. When you come back the app **logs in again by itself** ("Reconnecting…", with *Back to
  login* if you'd rather not). Outside a tavern, an idle logout leaves with a lag scroll as usual.
* The same happens when the connection drops (mobile data, changing Wi-Fi).
* The screen stays on while you play. On Android, **Back** closes what's open, innermost first; with
  nothing open it sends the app to the background, keeping the game.

The Last Gate
==================================================================================
<img src="TheLastGate.png?raw=true" alt="The Last Gate on iPhone" width="360">

Description
==================================================================================
A rework of [ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate), a modified
Mercenaries of Astonia v2. It brings the client to phones, tablets and the browser. One C client
(`Source/Client/*.c`) runs on every platform, with a touch interface built for each one around the
game map.

This repository holds only the clients. The game server is
[ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate), and the clients keep to its protocol and rules.

Supported platforms
==================================================================================
| Platform | What it is | Where |
| --- | --- | --- |
| **iPhone and iPad** | Native app: SDL2 with Metal, and a SwiftUI touch interface. On an iPad held sideways the interface moves into the map's corners. | [`Source/Client/ios`](Source/Client/ios/README.md) |
| **Android phones and tablets** | Native app: SDL2 with OpenGL ES, and a Jetpack Compose interface that matches the iOS app screen for screen. | [`Source/Client/android`](Source/Client/android/README.md) |
| **Browser** | The client compiled to WebAssembly, with a touch interface on phones. A small Node server bridges the page's WebSocket to the game server. | [`Source/Client/web`](Source/Client/web/README.md) |
| **Windows, Linux and macOS desktop** | An Electron app around the browser client. | [`Source/Client/web/electron`](Source/Client/web/electron) |
| **Linux (native)** | An SDL2 build of the client. | `Source/Client/Makefile.linux` |

Release builds for Windows, Linux and Android are attached to each
[GitHub release](../../releases). They are built by the workflows in `.github/workflows`.

Original Work
==================================================================================
Based on [ZarroTsu/TheLastGate](https://github.com/ZarroTsu/TheLastGate), which was pulled from
openMerc by dylanyaga: https://github.com/dylanyaga/openMerc

This repository is based on the Mercenaries of Astonia engine by Daniel Brockhaus.
Website: http://www.brockhaus.org/merc2.html

Privacy
==================================================================================
The apps collect nothing of their own; see the [privacy policy](PRIVACY.md).

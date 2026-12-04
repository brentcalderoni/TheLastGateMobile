# Mercenaries of Astonia v2 client - modified
Original code found at https://brockhaus.org/merc2.html. You will need to download the packaged graphic files from this site for the client to work properly.

You also need to move the images from gfx/overlays/ back into the gfx folder.

## Linux (native, SDL2)

The same sources build a native Linux client. Windows-only code is kept as-is behind `#ifndef TLG_SDL`; the Linux build replaces it with a small SDL2 layer:

| Windows | Linux |
| --- | --- |
| `WinMain`, window, message loop (`main.c`) | `sdl_main.c` (SDL events are fed to the same `MainWndProc`) |
| DirectDraw surfaces / flip (`dd.c`) | RGB565 buffers + one SDL streaming texture (`dd.c`, `#else` branches) |
| DirectSound (`sound.c`) | `sdl_sound.c` |
| "Game Setup" dialog (`options.c`, `MERC.RC`) | `launcher.c`, drawn in the game window |
| Registry, WinSock, Borland runtime | `platform.h` shims |

### Build

    sudo apt install build-essential pkg-config libsdl2-dev libpng-dev zlib1g-dev
    cd Source/Client
    make -f Makefile.linux dist

`dist` builds `thelastgate` and assembles a runnable client in `TheLastGate-linux/`: the binary, `gx00.*` and `sfx/` from `Resources/Packaged Files`, and a `pnglib.dat/.idx` rebuilt from `Resources/Gfx Compiler/gfx` by `make_pnglib.py` (the packaged pnglib is out of date and lacks e.g. the fonts).

    cd TheLastGate-linux && ./thelastgate

Command-line options are the same as on Windows (`-p port`, `-d datadir`, `-t`).

### Differences from the Windows client

* The window can be resized; the 1280x720 image is scaled to fit. "Fullscreen" uses the desktop resolution.
* F9 saves a PNG to `screenshots/` instead of copying the screen to the clipboard.
* Load/Save use `zenity` (or `kdialog`) for the file dialog.
* The ban-tracking ID kept in the registry on Windows is stored in `~/.config/thelastgate/unique`.
* `TLG.dat` and `.moa` character files use the same format on both platforms.
* `cursors.h` is generated from `MERC.RC` by `gen_cursors.py`.

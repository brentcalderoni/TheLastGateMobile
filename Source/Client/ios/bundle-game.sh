#!/bin/bash
# Xcode build phase: puts the game data (graphics, sounds) into the app as
# "game", where ios.c looks for it. The same files as the Linux client's
# "make dist"; pnglib is generated from Resources/Gfx Compiler once and cached
# in deps/game.
set -euo pipefail

IOS="$(cd "$(dirname "$0")" && pwd)"
CLIENT="$IOS/.."
RES="$CLIENT/../../Resources"
CACHE="$IOS/deps/game"
DEST="${TARGET_BUILD_DIR:?}/${UNLOCALIZED_RESOURCES_FOLDER_PATH:?}/game"

# Which graphics (gx00, gfx/) and sounds (sfx/): TLG_GAME_DATA=server (the
# default) the set the live server's Windows client ships, Resources/Server
# Files; vanilla the ones that came with this source, Resources/Packaged Files.
# pnglib is the same for both.
DATA="${TLG_GAME_DATA:-server}"
case "$DATA" in
	server)  SRC="$RES/Server Files" ;;
	vanilla) SRC="$RES/Packaged Files" ;;
	*) echo "error: TLG_GAME_DATA must be server or vanilla, not '$DATA'" >&2; exit 1 ;;
esac

if [ ! -f "$CACHE/.stamp" ] || [ "$CLIENT/make_pnglib.py" -nt "$CACHE/.stamp" ]; then
	echo "Preparing game data"
	rm -rf "$CACHE"
	mkdir -p "$CACHE"
	/usr/bin/python3 "$CLIENT/make_pnglib.py" "$RES/Gfx Compiler/gfx" "$CACHE"
	touch "$CACHE/.stamp"
fi
if [ "$(cat "$CACHE/.data" 2>/dev/null)" != "$DATA" ] || [ -n "$(find "$SRC" -newer "$CACHE/.data" -print -quit)" ]; then
	echo "Game data: $DATA ($SRC)"
	rm -rf "$CACHE/gfx" "$CACHE/sfx" "$CACHE/.data"
	mkdir -p "$CACHE/gfx" "$CACHE/sfx"
	cp "$SRC/gx00.dat" "$SRC/gx00.idx" "$CACHE/"
	cp "$SRC/gfx/"* "$CACHE/gfx/"
	cp "$SRC/sfx/"* "$CACHE/sfx/"
	echo "$DATA" > "$CACHE/.data"
fi

mkdir -p "$DEST"
rsync -a --delete --exclude .stamp --exclude .data "$CACHE/" "$DEST/"
# the quest guide's built-in locations (GameModel.swift: builtinQuestMarks)
cp "$CLIENT/quest-marks.json" "$DEST/"
# the explored map the game ships with (engine.c xmap_default; merge_map.py makes it)
if [ -f "$CLIENT/default.map" ]; then cp "$CLIENT/default.map" "$DEST/"; else rm -f "$DEST/default.map"; fi

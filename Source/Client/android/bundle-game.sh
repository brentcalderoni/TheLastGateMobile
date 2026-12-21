#!/bin/bash
# Gradle runs this before packaging (task bundleGame): puts the game data
# (graphics, sounds) into the APK's assets as "game", which MainActivity
# unpacks on first launch. The same files as the Linux client's "make dist";
# pnglib is generated from Resources/Gfx Compiler once and cached in deps/game
# (or taken from the iOS app's cache).
set -euo pipefail

AND="$(cd "$(dirname "$0")" && pwd)"
CLIENT="$AND/.."
RES="$CLIENT/../../Resources"
CACHE="$AND/deps/game"
DEST="${1:?usage: bundle-game.sh <assets dir>}/game"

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
	python3 "$CLIENT/make_pnglib.py" "$RES/Gfx Compiler/gfx" "$CACHE"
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
# the quest guide's built-in locations (GameModel.kt: builtinQuestMarks)
cp "$CLIENT/quest-marks.json" "$DEST/"
# the explored map the game ships with (engine.c xmap_default; merge_map.py makes it)
if [ -f "$CLIENT/default.map" ]; then cp "$CLIENT/default.map" "$DEST/"; else rm -f "$DEST/default.map"; fi
# what MainActivity compares (not a dot-file: those are left out of an APK's assets) to decide whether to unpack again
(cd "$DEST" && find . -type f ! -name VERSION -exec wc -c {} + | sort | cksum | cut -d" " -f1) > "$DEST/VERSION"

#!/bin/bash
# One-time setup for the Android app: downloads SDL2 and libpng into deps/,
# checks them, and prepares SDL's Java glue (deps/sdl-java). Run it before
# building:
#
#   cd Source/Client/android && ./fetch-deps.sh
#
# Safe to run again (skips what's done). Uses the iOS app's downloads when
# they're already there.
set -euo pipefail
cd "$(dirname "$0")"

SDL_VER=2.32.10
SDL_SHA=5f5993c530f084535c65a6879e9b26ad441169b3e25d789d83287040a9ca5165
PNG_VER=1.6.50
PNG_SHA=71158e53cfdf2877bc99bcab33641d78df3f48e6e0daad030afe9cb8c031aa46

mkdir -p deps
cd deps

fetch() {	# url file sha256
	if [ ! -f "$2" ] && [ -f "../../ios/deps/$2" ]; then cp "../../ios/deps/$2" "$2"; fi
	if [ ! -f "$2" ]; then
		echo "Downloading $2"
		curl -fL --retry 3 -o "$2.part" "$1"
		mv "$2.part" "$2"
	fi
	if [ "$(shasum -a 256 "$2" | cut -d' ' -f1)" != "$3" ]; then
		echo "error: $2 doesn't match its checksum; delete it and try again" >&2
		exit 1
	fi
}

fetch "https://github.com/libsdl-org/SDL/releases/download/release-$SDL_VER/SDL2-$SDL_VER.tar.gz" "SDL2-$SDL_VER.tar.gz" "$SDL_SHA"
fetch "https://github.com/pnggroup/libpng/archive/refs/tags/v$PNG_VER.tar.gz" "libpng-$PNG_VER.tar.gz" "$PNG_SHA"

if [ ! -f SDL2/.version-$SDL_VER ]; then
	rm -rf SDL2 "SDL2-$SDL_VER" sdl-java
	tar xzf "SDL2-$SDL_VER.tar.gz"
	mv "SDL2-$SDL_VER" SDL2
	touch SDL2/.version-$SDL_VER
fi

if [ ! -f libpng/.version-$PNG_VER ]; then
	rm -rf libpng "libpng-$PNG_VER"
	tar xzf "libpng-$PNG_VER.tar.gz"
	mv "libpng-$PNG_VER" libpng
	cp libpng/scripts/pnglibconf.h.prebuilt libpng/pnglibconf.h
	touch libpng/.version-$PNG_VER
fi

# SDL's Java side (SDLActivity and friends). SDLActivity becomes a
# ComponentActivity so the Compose interface can live in its window.
if [ ! -f sdl-java/.version-$SDL_VER ]; then
	rm -rf sdl-java
	mkdir -p sdl-java
	cp -R SDL2/android-project/app/src/main/java/org sdl-java/
	perl -pi -e 's/^public class SDLActivity extends Activity /public class SDLActivity extends androidx.activity.ComponentActivity /' \
		sdl-java/org/libsdl/app/SDLActivity.java
	grep -q 'extends androidx.activity.ComponentActivity' sdl-java/org/libsdl/app/SDLActivity.java || {
		echo "error: could not patch SDLActivity.java" >&2; exit 1; }
	touch sdl-java/.version-$SDL_VER
fi

echo "Dependencies ready in $(pwd)"

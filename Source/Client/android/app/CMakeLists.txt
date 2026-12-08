# The game for Android: the same C sources as the Linux, browser and iOS
# clients (../../*.c), with SDL2 and libpng built from deps/ (fetch-deps.sh).
cmake_minimum_required(VERSION 3.22)
project(TheLastGate C)

set(DEPS ${CMAKE_CURRENT_SOURCE_DIR}/../deps)
set(CLIENT ${CMAKE_CURRENT_SOURCE_DIR}/../..)

# SDL2 as libSDL2.so (SDLActivity loads it, then libmain.so)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${DEPS}/SDL2 SDL2)

add_library(png STATIC
	${DEPS}/libpng/png.c ${DEPS}/libpng/pngerror.c ${DEPS}/libpng/pngget.c ${DEPS}/libpng/pngmem.c
	${DEPS}/libpng/pngpread.c ${DEPS}/libpng/pngread.c ${DEPS}/libpng/pngrio.c ${DEPS}/libpng/pngrtran.c
	${DEPS}/libpng/pngrutil.c ${DEPS}/libpng/pngset.c ${DEPS}/libpng/pngtrans.c ${DEPS}/libpng/pngwio.c
	${DEPS}/libpng/pngwrite.c ${DEPS}/libpng/pngwtran.c ${DEPS}/libpng/pngwutil.c)
target_include_directories(png PUBLIC ${DEPS}/libpng)
target_compile_definitions(png PRIVATE PNG_ARM_NEON_OPT=0)
target_link_libraries(png PUBLIC z)

add_library(main SHARED
	${CLIENT}/android.c ${CLIENT}/sdl_main.c ${CLIENT}/launcher.c ${CLIENT}/sdl_sound.c ${CLIENT}/main.c
	${CLIENT}/engine.c ${CLIENT}/inter.c ${CLIENT}/socket.c ${CLIENT}/dd.c ${CLIENT}/conv.c
	${CLIENT}/options.c ${CLIENT}/mobile.c ${CLIENT}/mobile_ui.c)
# 1: leave out keeping the explored map between runs (../platform.h);
# set with ./gradlew -PnoMapExtras
set(TLG_NO_MAP_EXTRAS 0 CACHE STRING "leave out the map extras")
target_compile_definitions(main PRIVATE TLG_SDL=1 TLG_ANDROID=1 TLG_NO_MAP_EXTRAS=${TLG_NO_MAP_EXTRAS})
# the game's C is old; same allowances as Makefile.linux / the iOS project
target_compile_options(main PRIVATE -std=gnu11 -w -fno-strict-aliasing -fwrapv
	-Wno-implicit-int -Wno-int-conversion -Wno-incompatible-pointer-types
	-Wno-incompatible-function-pointer-types -Wno-deprecated-non-prototype -Wno-return-type
	-Wno-implicit-function-declaration)
# the original sources include "dd.h"; on a case-sensitive filesystem (Linux) it's DD.H
configure_file(${CLIENT}/DD.H ${CMAKE_CURRENT_BINARY_DIR}/include/dd.h COPYONLY)
target_include_directories(main PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/include)
target_link_libraries(main SDL2 png log android)

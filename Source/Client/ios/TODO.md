# iOS app: to do

## Adopt the UIScene life cycle (before building with the Xcode 27 / iOS 27 SDK)

Xcode warns when building for a phone or iPad:

> `UIScene` life cycle is now required when building with the latest SDKs. Apps that don't adopt will fail to launch.

**Status:** only a warning for now. With Xcode 26.6 (iOS SDK 26.5) the app launches and runs fine. Apple has said that
once apps are built with the next major SDK (Xcode 27 / iOS 27), an app without the scene life cycle won't launch.
This must be done before we switch to that SDK. Android is not affected.

### Why we're on the old life cycle

- We don't create the app ourselves: `ios.c` `main()` hands off to `SDL_UIKitRunApp`, and SDL 2.32.10
  (pulled in by `fetch-deps.sh`) uses the old app-delegate setup. It never mentions `UIScene`.
- SDL creates its windows from the screen size, without attaching them to a scene:
  - `deps/SDL2/src/video/uikit/SDL_uikitwindow.m` (the game window)
  - `deps/SDL2/src/video/uikit/SDL_uikitappdelegate.m` (the launch window)
  - `deps/SDL2/src/video/uikit/SDL_uikitmessagebox.m` (the message-box window)
- `TheLastGate/Info.plist` has no `UIApplicationSceneManifest`.
- The Swift side is fine: `Bridge.swift` hooks into SDL's root view controller and listens for `UIApplication`
  notifications, which iOS still sends to apps that use scenes. SDL2's own life-cycle events
  (`SDL_uikitevents.m`) also come from these notifications, not from app-delegate methods.

### Options

1. **Patch SDL2 (recommended, smaller):**
   - Add a `UIApplicationSceneManifest` to `Info.plist` and a small scene delegate.
   - Change SDL's three window-creation spots to attach the window to the active `UIWindowScene` (`initWithWindowScene:`).
   - Handle the timing: with scenes, the scene connects *after* `didFinishLaunching`, so SDL's startup (`SDL_main`)
     has to wait for the scene before creating the game window.
   - Apply the patch from `fetch-deps.sh` so a fresh checkout still gets it.
   - Test on a phone and an iPad, including going to the background and back and turning the device.
2. **Move to SDL3:** recent SDL3 versions support scenes natively, but that means porting `sdl_main.c` and the
   rest of the client code that calls SDL. Much bigger job.

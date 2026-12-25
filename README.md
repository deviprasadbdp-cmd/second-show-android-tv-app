# Second Show — Android TV app shell

Second Show is a lightweight Android TV wrapper that opens BingeBang's own TV-mode interface in a native Android WebView. It does not recreate or replace BingeBang's catalogue or player.

## Target device
- Android TV 9 / API 28 or later
- Hisense television with Android System WebView installed
- Landscape TV display and D-pad remote

## Behaviour
- Starts at `https://bingebang.club/`, reads the gateway's current **Main domain - in use now** link, then opens the selected site.
- Falls back to the last working domain, then `https://bingebang.sx`, if the gateway cannot be read.
- Keeps cookies and DOM storage enabled for the website's login/session.
- Uses immersive full-screen mode and supports HTML video fullscreen through `WebChromeClient`.
- Keeps WebView hardware acceleration and Chromium's normal media pipeline enabled. The wrapper does not proxy, transcode, compress, resize, or re-encode the media stream.
- D-pad and OK continue to BingeBang's TV-mode page/player. Media Play/Pause, Play, Pause, Fast Forward and Rewind remote keys are routed to a same-origin HTML5 video when accessible.
- Press the remote's **MENU** or **SETTINGS** key to open Second Show playback settings. The **Prefer 1080p when available** preference is enabled by default and saved across launches.
- The wrapper makes a best-effort attempt to choose 1080p from a quality menu exposed by an accessible player. **Manual player quality selection and automatic 1080p selection cannot be guaranteed for cross-origin embedded players**; use BingeBang's own on-screen player settings when the embedded player does not expose its controls to the wrapper.
- The settings dialog includes **Open player quality controls**, which attempts to open BingeBang's own quality/settings menu where it can be accessed.
- Short Back navigates browser history or exits fullscreen; holding Back for 750 ms exits the app.

## Build
Open this folder in Android Studio and build the `app` debug variant, or run:

```bash
gradle assembleDebug
```

The debug APK is normally written to `app/build/outputs/apk/debug/app-debug.apk` (application ID has `.debug` suffix).

## Important limitations
- This is an independent personal wrapper, not an official BingeBang app.
- BingeBang controls the site/player implementation and available stream qualities. The wrapper cannot create a 1080p source when none is offered.
- Cross-origin iframe/player content cannot be inspected or controlled by the wrapper because of browser security boundaries. In that case the player's own controls must be used.
- The supplied Hisense remote's exact key mapping and the custom player's seek/pause behaviour must be validated on the physical TV.
- TV-specific validation requires installing and trying the APK on the physical Hisense TV.

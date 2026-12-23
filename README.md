# Second Show — Android TV app shell

Second Show is a lightweight Android TV wrapper that opens BingeBang's own TV-mode interface in a native Android WebView. It does not recreate or replace BingeBang's catalogue or player.

## Target device
- Android TV 9 / API 28 or later
- Hisense television with Android System WebView installed
- Landscape TV display and D-pad remote

## Behaviour
- Starts at `https://bingebang.club/`, reads the gateway's current **Main domain - in use now** link, then opens `/tv-mode` on that domain.
- Falls back to the last working domain, then `https://bingebang.sx`, if the gateway cannot be read.
- Keeps cookies and DOM storage enabled for the website's login/session.
- Uses immersive full-screen mode and supports HTML video fullscreen through `WebChromeClient`.
- Hides WebView scrollbars and injects scrollbar-only CSS. It does not disable page scrolling.
- D-pad and OK are passed through to BingeBang. Short Back navigates browser history; holding Back for 750 ms exits the app.

## Build
Open this folder in Android Studio and build the `app` debug variant, or run:

```bash
gradle assembleDebug
```

The debug APK is normally written to `app/build/outputs/apk/debug/app-debug.apk` (application ID has `.debug` suffix).

## Important limitations
- This is an independent personal wrapper, not an official BingeBang app.
- The site/player controls remain controlled by BingeBang. D-pad seek/pause behaviour depends on its TV-mode page and player implementation. The supplied Hisense remote has no dedicated media keys.
- Cookies cannot be transferred between different domain names. If BingeBang changes domains, its account data may sync server-side, but the user may need to sign in again on the new domain.
- Cross-origin iframe/player content cannot be restyled from the wrapper. The app hides its own WebView scrollbars; player-internal scrollbars, if any, must be assessed on the TV.
- TV-specific validation still requires installing and trying the APK on the physical Hisense TV. This workspace has no Android SDK/Gradle installation or Android TV emulator, so it cannot produce or honestly certify a tested APK here.

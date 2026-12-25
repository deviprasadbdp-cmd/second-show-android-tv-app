# Second Show 3.0.3 — Android TV

Second Show is a zero-registration Android TV app with a native catalogue and local watchlist/Continue Watching. Catalogue metadata comes from the public Cinemeta service; playback is handed to BingeAPI's embedded player.

## Playback

- Second Show embeds the BingeAPI player directly in a WebView. It does not proxy, re-encode, compress, or transcode the video stream.
- The native playback overlay appears briefly, then D-pad focus is handed to the embedded player.
- Hold **OK** for about 0.7 seconds to enable pointer mode. Use the four arrows to move the visible cursor and **OK** to click a control inside the embedded BingeAPI player. This is a fallback for menus that do not respond to D-pad navigation.
- Press **BACK** to leave pointer mode and return to Second Show's playback controls.
- Use **Quality / Menu** to return to the embedded player, then use pointer mode to click its quality, subtitle, or server menus when needed.
- Playback position, My List, and Continue Watching are stored locally on this TV. No account or registration is required.

## Quality preference limitation

BingeAPI documents manual quality selection in its player UI, but its current embed URL options and `postMessage` command API do not expose a command or parameter for forcing a default resolution such as 1080p. Second Show therefore does not display a fake "Prefer 1080p" setting. Choose quality manually in the BingeAPI player menu; a global automatic 1080p preference requires support from the player API.

## Build

Open this project in Android Studio and build the `app` debug variant, or run:

```bash
gradle assembleDebug
```

The debug APK is normally written to `app/build/outputs/apk/debug/app-debug.apk`.

## Target device

- Android TV 9 / API 28 or later
- Landscape display and D-pad remote

Second Show is an independent personal project and is not affiliated with BingeAPI, IMDb, or Stremio.

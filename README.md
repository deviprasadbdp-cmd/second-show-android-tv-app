# Second Show 3.0.3 — Android TV

Second Show is a zero-registration Android TV app with a native catalogue and local watchlist/Continue Watching. Catalogue metadata comes from the public Cinemeta service; playback is handed to BingeAPI's embedded player.

## Playback

- Second Show embeds the BingeAPI player directly in a WebView. It does not proxy, re-encode, compress, or transcode the video stream.
- The native playback overlay appears briefly, then D-pad focus is handed to the embedded player so its own controls remain accessible on a TV remote.
- Use **Quality / Menu** (or the BingeAPI player controls) to open the embedded player's menu for manual quality, subtitle, and server selection.
- The app's controls remain available by pressing **BACK** while the embedded player has focus.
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

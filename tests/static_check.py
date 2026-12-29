from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = (root / "app/src/main/java/com/secondshow/tv/MainActivity.java").read_text()
api = (root / "app/src/main/java/com/secondshow/tv/CinemetaApi.java").read_text()
model = (root / "app/src/main/java/com/secondshow/tv/MediaItem.java").read_text()
player = (root / "app/src/main/assets/player.html").read_text()
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
gradle = (root / "app/build.gradle").read_text()
smoke_test = root / "tests/android_tv_emulator_smoke.py"

ns = {"a": "http://schemas.android.com/apk/res/android"}
assert manifest.find("uses-permission[@a:name='android.permission.INTERNET']", ns) is not None
activity = manifest.find(".//activity", ns)
assert activity is not None
assert activity.attrib["{http://schemas.android.com/apk/res/android}screenOrientation"] == "landscape"
categories = [x.attrib.get("{http://schemas.android.com/apk/res/android}name")
              for x in activity.findall(".//category", ns)]
assert "android.intent.category.LEANBACK_LAUNCHER" in categories
assert manifest.find(".//data", ns) is None
assert re.search(r"minSdk\s+28", gradle)
assert "versionCode 26" in gradle
assert "versionName '3.0.3-tv-player-ui'" in gradle

# One-tap first launch: no user tokens, accounts, pairing, or registration.
for forbidden in ["tmdb_token", "tmdb_session", "startTmdbApproval", "authentication/token/new",
                  "registration code", "pairing code"]:
    assert forbidden not in java.lower(), forbidden
assert "renderHome();" in java
assert "Loading titles" in java
assert "return value.getByteCount();" in java
assert "retryCurrentTitle()" in java
assert "Retry this title" in java
assert "prefs.getString(cacheKey, \"\")" in java
assert "prefs.edit().putString(cacheKey, meta.toString()).apply();" in java

# Official Cinemeta v3 metadata and catalog/search endpoints; IDs must be IMDb IDs.
assert "https://v3-cinemeta.strem.io" in api
assert "/catalog/" in api and "/meta/" in api
assert 'matches("tt[0-9]+")' in api
assert "catalog(type, catalogId, extraName, extraValue)" in java
assert "CinemetaApi.metadata(item.type, item.id)" in java
assert "CinemetaApi.downloadImage" in java
assert "Authorization" not in api

# BingeAPI officially accepts IMDb IDs and provides remote-safe command bridge.
assert "https://bingeapi.st" in java
assert "/embed/tv/" in java and "/embed/movie/" in java
assert "autoplay=1" in java and "resume=0" in java
assert "bingeapi_player_command" in player and "bingeapi_player" in player
for cmd in ["play", "pause", "seek", "volume", "mute", "unmute", "fullscreen"]:
    assert cmd in java
assert "onShowCustomView" in java and "onHideCustomView" in java

# TV playback UX: overlay auto-hides, and the native remote can hand focus to the embedded player UI.
assert "schedulePlayerOverlayHide()" in java
assert "enterEmbeddedPlayerControls()" in java
assert "focusEmbeddedPlayer(false)" in java
assert "Quality / Menu" in java
assert "remotePointerMode" in java
assert "enableRemotePointerMode()" in java
assert "MotionEvent.ACTION_DOWN" in java and "MotionEvent.ACTION_UP" in java
assert "MotionEvent.ACTION_HOVER_ENTER" in java and "MotionEvent.ACTION_HOVER_MOVE" in java
assert "dispatchGenericMotionEvent(hover)" in java
assert "dispatchTouchEvent(down)" in java and "dispatchTouchEvent(up)" in java
assert "target.dispatchTouchEvent" not in java
assert 'sendCommand("toggle", null)' in java
assert "Hold OK for pointer mode" in java
assert "hideSearchKeyboardOnBack()" in java
assert "InputMethodManager" in java
assert 'shell("input", "keyevent", "4")' in smoke_test.read_text()
assert 'tap_label("Inception", exact=True, side="left"' in smoke_test.read_text()
assert "event.isLongPress()" in java
assert "KeyEvent.FLAG_LONG_PRESS" in java
assert "pointer_mode=on" in java and "tap_dispatched" in java
assert "pendingPlayerCommands" in java
assert "flushPendingPlayerCommands()" in java
for player_event in ["seek", "volume", "mute", "unmute", "fullscreen", "exitfullscreen"]:
    assert '"' + player_event + '".equals(event)' in java
assert "window.secondShowFocusPlayer" in player
assert "tabindex=\"0\"" in player
assert "setVisibility(View.GONE)" in java
assert "loadPoster(item.item.poster, poster)" in java
assert "ProgressBar" in java

# Local watchlist and Continue Watching; no cloud account required.
for item in ["watchlist", "progress", "Continue Watching", "saveCurrentProgress",
             "findProgress", "removeProgress", "LONG_BACK_MS", "KEYCODE_BACK"]:
    assert item in java, item
assert "AndroidKeyStore" not in java
assert "sandbox=" not in player
assert "bingebang.club" not in java.lower() and "tv-mode" not in java.lower()
smoke_test = root / "tests/android_tv_emulator_smoke.py"
assert smoke_test.exists()
assert "uiautomator" in smoke_test.read_text()
assert "Focus UI label with touchscreen" in smoke_test.read_text()
assert 'shell("input", "keyevent", "23")' in smoke_test.read_text()
assert "window-hierarchy.xml" in smoke_test.read_text()
assert "keyevent" in smoke_test.read_text()
print("PASS: catalogue, BingeAPI bridge, documented player events, real Activity-level TV pointer dispatch, local resume, and Android 9 manifest.")

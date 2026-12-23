from pathlib import Path
import re  # Used to validate the Android minimum SDK declaration.
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = (root / "app/src/main/java/com/secondshow/tv/MainActivity.java").read_text()
html = (root / "app/src/main/assets/player.html").read_text()
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
gradle = (root / "app/build.gradle").read_text()

ns = {"a": "http://schemas.android.com/apk/res/android"}
assert manifest.find("uses-permission[@a:name='android.permission.INTERNET']", ns) is not None
activity = manifest.find(".//activity", ns)
assert activity is not None
assert activity.attrib["{http://schemas.android.com/apk/res/android}screenOrientation"] == "landscape"
assert any(
    category.attrib.get("{http://schemas.android.com/apk/res/android}name")
    == "android.intent.category.LEANBACK_LAUNCHER"
    for category in activity.findall(".//category", ns)
)

assert re.search(r"minSdk\s+28", gradle)
assert "versionCode 15" in gradle
assert "versionName '1.2.0-bingeapi-player-poc'" in gradle

# Playback integration uses the documented public BingeAPI iframe endpoint.
assert "https://bingeapi.st/embed/movie/27205" in html
assert "autoplay=0" in html
assert "allow=\"autoplay; fullscreen; picture-in-picture; encrypted-media\"" in html
assert "allowfullscreen" in html
assert "sandbox=" not in html

# Android TV remote and fullscreen behaviour.
assert "LONG_BACK_MS = 750L" in java
assert "held >= LONG_BACK_MS" in java
assert "KEYCODE_BACK" in java
assert "KEYCODE_DPAD" not in java or "D-pad" in java
assert "onShowCustomView" in java and "onHideCustomView" in java
assert "setAcceptThirdPartyCookies(webView, true)" in java
assert "setMediaPlaybackRequiresUserGesture(false)" in java
assert "MIXED_CONTENT_NEVER_ALLOW" in java
assert "loadDataWithBaseURL(PLAYER_BASE_URL" in java

# The proof-of-concept must not regress to the broken catalogue wrapper.
assert "bingebang.club" not in java
assert "GATEWAY_URL" not in java
assert "tv-mode" not in java

print("PASS: Android TV manifest, Android 9 minimum, documented BingeAPI embed, secure WebView settings, fullscreen playback hooks, and long-Back handling.")

from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = (root / "app/src/main/java/com/secondshow/tv/MainActivity.java").read_text()
api = (root / "app/src/main/java/com/secondshow/tv/TmdbApi.java").read_text()
model = (root / "app/src/main/java/com/secondshow/tv/MediaItem.java").read_text()
player = (root / "app/src/main/assets/player.html").read_text()
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
gradle = (root / "app/build.gradle").read_text()

ns = {"a": "http://schemas.android.com/apk/res/android"}
assert manifest.find("uses-permission[@a:name='android.permission.INTERNET']", ns) is not None
activity = manifest.find(".//activity", ns)
assert activity is not None
assert activity.attrib["{http://schemas.android.com/apk/res/android}screenOrientation"] == "landscape"
categories = [x.attrib.get("{http://schemas.android.com/apk/res/android}name")
              for x in activity.findall(".//category", ns)]
assert "android.intent.category.LEANBACK_LAUNCHER" in categories
assert "secondshow" in manifest.find(".//data", ns).attrib.values()

assert re.search(r"minSdk\\s+28", gradle)
assert "versionCode 20" in gradle
assert "versionName '2.0.0-native-tv-catalogue'" in gradle

# Native TV catalogue and standard D-pad accessible controls.
for text in ["renderHome()", "renderMovies()", "renderSeries()", "renderSearch()",
             "renderMyList()", "renderSettings()", "renderAbout()", "createMediaCard",
             "KEYCODE_BACK", "held >= LONG_BACK_MS", "KEYCODE_DPAD_CENTER",
             "addPlayerControl", "togglePlayback()", "seekBy(-10)", "seekBy(10)",
             "chooseSubtitle()", "chooseServerPriority()"]:
    assert text in java, text

# TMDB catalogue, search, season/episode and user watchlist integrations.
for text in ["/trending/movie/week", "/trending/tv/week", "/search/multi",
             "/tv/", "/watchlist", "/authentication/token/new", "/authentication/session/new",
             "tmdb-auth", "tmdb_token", "tmdb_session"]:
    assert text in java, text
assert "Authorization" in api and "Bearer " in api
assert "https://api.themoviedb.org/3" in api
assert "https://image.tmdb.org/t/p/w342" in model

# Public BingeAPI iframe and documented player bridge commands/events.
assert "https://bingeapi.st" in java
assert "bingeapi_player_command" in player
assert "bingeapi_player" in player
for command in ['"play"', '"pause"', '"seek"', '"mute"', '"unmute"']:
    assert command in java or command in player

# No scraping or private stream extraction.
assert "bingebang.club" not in java.lower()
assert "tv-mode" not in java.lower()
assert "sandbox=" not in player

print("PASS: native Android TV screens, remote controls, TMDB client/auth/watchlist, BingeAPI embed bridge, and Android 9 manifest.")

from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = (root / "app/src/main/java/com/secondshow/tv/MainActivity.java").read_text()
api = (root / "app/src/main/java/com/secondshow/tv/TmdbApi.java").read_text()
model = (root / "app/src/main/java/com/secondshow/tv/MediaItem.java").read_text()
secure = (root / "app/src/main/java/com/secondshow/tv/SecureStore.java").read_text()
player = (root / "app/src/main/assets/player.html").read_text()
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
gradle = (root / "app/build.gradle").read_text()

ns = {"a": "http://schemas.android.com/apk/res/android"}
assert manifest.find("uses-permission[@a:name='android.permission.INTERNET']", ns) is not None
activity = manifest.find(".//activity", ns)
assert activity is not None
assert activity.attrib["{http://schemas.android.com/apk/res/android}screenOrientation"] == "landscape"
categories = [x.attrib.get("{http://schemas.android.com/apk/res/android}name") for x in activity.findall(".//category", ns)]
assert "android.intent.category.LEANBACK_LAUNCHER" in categories
assert manifest.find(".//data[@a:scheme='secondshow'][@a:host='tmdb-auth']", ns) is not None
assert re.search(r"minSdk\s+28", gradle)
assert "versionCode 22" in gradle
assert "versionName '2.0.2-native-tv-attribution'" in gradle

for item in ["renderHome()", "renderMovies()", "renderSeries()", "renderSearch()", "renderMyList()",
             "renderSettings()", "renderAbout()", "KEYCODE_BACK", "held >= LONG_BACK_MS",
             "createMediaCard", "launchPlayer", "addRow", "loadEpisodes", "startTmdbApproval",
             "toggleList", "playerControl", "chooseSubtitle", "chooseServers"]:
    assert item in java, item
for item in ["/trending/movie/week", "/trending/tv/week", "/search/multi", "/watchlist",
             "/authentication/token/new", "/authentication/session/new"]:
    assert item in java, item
assert "Authorization" in api and "Bearer " in api
assert "https://api.themoviedb.org/3" in api
assert "https://image.tmdb.org/t/p/w342" in model
assert "AndroidKeyStore" in secure and "AES/GCM/NoPadding" in secure
assert "secureStore.put(\"tmdb_token\"" in java
assert "secureStore.put(\"tmdb_session\"" in java
assert "blue_short-8e7b30f73a4020692ccca9c88bafe5dcb6f8a62a4c6bc55cd9ba82bb2cd95f6c.svg" in java
assert "This product uses the TMDB API but is not endorsed or certified by TMDB." in java
assert "if (!\"tv\".equals(type) && !\"movie\".equals(type)) continue;" in java
assert "https://bingeapi.st" in java
assert "bingeapi_player_command" in player and "bingeapi_player" in player
assert "sandbox=" not in player
assert "bingebang.club" not in java.lower() and "tv-mode" not in java.lower()
print("PASS: native Android TV catalogue, TMDB API and watchlist, TV navigation, BingeAPI player bridge and Android 9 manifest.")

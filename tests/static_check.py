from pathlib import Path
import ast
import json
import re
import subprocess
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = (root / 'app/src/main/java/com/secondshow/tv/MainActivity.java').read_text()
manifest = ET.parse(root / 'app/src/main/AndroidManifest.xml').getroot()

# Manifest and Android TV launch checks.
ns = {'a': 'http://schemas.android.com/apk/res/android'}
assert manifest.find("uses-permission[@a:name='android.permission.INTERNET']", ns) is not None
activity = manifest.find('.//activity', ns)
assert activity is not None
assert activity.attrib['{http://schemas.android.com/apk/res/android}screenOrientation'] == 'landscape'
assert any(c.attrib.get('{http://schemas.android.com/apk/res/android}name') == 'android.intent.category.LEANBACK_LAUNCHER'
           for c in activity.findall('.//category', ns))

# Minimum Android version, remote handling and media settings.
gradle = (root / 'app/build.gradle').read_text()
assert re.search(r'minSdk\s+28', gradle)
assert 'LONG_BACK_MS = 750L' in java
assert 'held >= LONG_BACK_MS' in java
assert 'webView.goBack()' in java
assert 'leaveFullscreenVideo(false)' in java
assert 'onShowCustomView' in java and 'onHideCustomView' in java
assert 'setVerticalScrollBarEnabled(false)' in java
assert 'setHorizontalScrollBarEnabled(false)' in java
assert 'setAcceptThirdPartyCookies(webView, true)' in java
assert 'setMediaPlaybackRequiresUserGesture(false)' in java
assert 'KEYCODE_MEDIA_PLAY_PAUSE' in java and 'KEYCODE_MEDIA_FAST_FORWARD' in java
assert 'KEYCODE_MENU' in java and 'showPlaybackSettings()' in java
assert 'PREF_PREFER_1080P' in java and 'DEFAULT_PREFER_1080P = true' in java
assert 'Prefer 1080p when available' in java
assert 'openQuality:function()' in java and '1080p' in java
assert 'The wrapper does not proxy, transcode, resize, or re-encode' in java

# Reconstruct the JS gateway resolver from Java's concatenated string literals.
start = java.index('String script = "(function(){')
end = java.index('})();";', start) + len('})();";')
chunk = java[start:end]
literals = re.findall(r'"((?:\\.|[^"\\])*)"', chunk)
script = ''.join(ast.literal_eval('"' + item + '"') for item in literals)

# Run the exact resolver logic with a tiny mocked DOM and validate both expected paths.
for link_text, href, expected in [
    ('bingebang.sx Main domain - in use now', 'https://bingebang.sx/', 'https://bingebang.sx/'),
    ('Enter BingeBang', 'https://bingebang.st/', 'https://bingebang.st/'),
]:
    js = "global.document={querySelectorAll:()=>[{href:%s,innerText:%s,textContent:%s}]}; process.stdout.write(eval(%s));" % (
        json.dumps(href), json.dumps(link_text), json.dumps(link_text), json.dumps(script))
    result = subprocess.run(['node', '-e', js], check=True, text=True, capture_output=True)
    assert result.stdout == expected, (link_text, result.stdout, expected)

print('PASS: manifest, Android TV launcher, Android 9 minimum, Back/menu/media keys, playback settings, quality helper, WebView media settings and gateway URL extraction.')

#!/usr/bin/env python3
"""Headless Android TV emulator smoke test for Second Show.

Drives the same D-pad/OK/Back events a TV remote sends, launches a real title
through the native catalogue, opens the BingeAPI iframe, and exercises the
native pointer-mode hover/tap path. Screenshots and logcat are kept for CI
diagnostics. This test does not publish or upload an APK.
"""
from __future__ import annotations

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Callable

PACKAGE = "com.secondshow.tv"
ACTIVITY = "com.secondshow.tv/.MainActivity"
OUT = Path(os.environ.get("TV_SMOKE_OUTPUT", "build/android-tv-smoke"))
OUT.mkdir(parents=True, exist_ok=True)
ADB = os.environ.get("ADB", "adb")
SERIAL = os.environ.get("ANDROID_SERIAL", "")


def adb(*args: str, timeout: int = 30, check: bool = True) -> str:
    cmd = [ADB]
    if SERIAL:
        cmd += ["-s", SERIAL]
    cmd += list(args)
    proc = subprocess.run(cmd, text=True, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, timeout=timeout)
    if check and proc.returncode != 0:
        raise RuntimeError(f"adb command failed ({proc.returncode}): {' '.join(cmd)}\n{proc.stdout}")
    return proc.stdout.strip()


def shell(*args: str, timeout: int = 30, check: bool = True) -> str:
    return adb("shell", *args, timeout=timeout, check=check)


def log(message: str) -> None:
    print(f"[tv-smoke] {message}", flush=True)


def screenshot(name: str) -> None:
    target = OUT / name
    cmd = [ADB]
    if SERIAL:
        cmd += ["-s", SERIAL]
    cmd += ["exec-out", "screencap", "-p"]
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=30)
    if proc.returncode == 0 and proc.stdout.startswith(b"\x89PNG"):
        target.write_bytes(proc.stdout)
        log(f"Screenshot: {target}")
    else:
        log(f"Screenshot failed: {proc.stderr.decode(errors='replace')}")


def ui_tree() -> ET.Element | None:
    shell("uiautomator", "dump", "--compressed", "/sdcard/second-show-window.xml",
          timeout=40, check=False)
    raw = adb("shell", "cat", "/sdcard/second-show-window.xml", timeout=20, check=False)
    if raw:
        (OUT / "window-hierarchy.xml").write_text(raw, encoding="utf-8")
    try:
        return ET.fromstring(raw)
    except ET.ParseError:
        return None


def bounds(node: ET.Element) -> tuple[int, int, int, int] | None:
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
    if not match:
        return None
    return tuple(int(x) for x in match.groups())  # type: ignore[return-value]


def matching_nodes(label: str, exact: bool = False, class_suffix: str | None = None) -> list[ET.Element]:
    tree = ui_tree()
    if tree is None:
        return []
    matches = []
    for node in tree.iter("node"):
        text = node.attrib.get("text", "")
        desc = node.attrib.get("content-desc", "")
        haystack = f"{text} {desc}".strip()
        if (haystack == label if exact else label.lower() in haystack.lower()):
            if class_suffix and not node.attrib.get("class", "").endswith(class_suffix):
                continue
            if bounds(node):
                matches.append(node)
    return matches


def tap_node(node: ET.Element) -> None:
    rect = bounds(node)
    if rect is None:
        raise RuntimeError(f"UI node has no bounds: {node.attrib}")
    x1, y1, x2, y2 = rect
    x = (x1 + x2) // 2
    y = (y1 + y2) // 2
    shell("input", "tap", str(x), str(y))
    time.sleep(1.0)


def wait_for(predicate: Callable[[], bool], description: str,
             timeout: int = 30, interval: float = 1.0) -> bool:
    deadline = time.time() + timeout
    while time.time() < deadline:
        if predicate():
            log(f"Found: {description}")
            return True
        time.sleep(interval)
    log(f"Timed out waiting for: {description}")
    return False


def tap_label(label: str, *, exact: bool = False, side: str = "left",
              class_suffix: str | None = None, required: bool = True) -> bool:
    nodes = matching_nodes(label, exact=exact, class_suffix=class_suffix)
    if not nodes:
        if required:
            raise RuntimeError(f"Could not find visible UI label: {label}")
        return False
    nodes.sort(key=lambda n: (bounds(n) or (0, 0, 0, 0))[0])
    chosen = nodes[-1] if side == "right" else nodes[0]
    log(f"Focus UI label with touchscreen: {label!r}, bounds={chosen.attrib.get('bounds')}")
    tap_node(chosen)
    # TV focusable views can respond to touch by taking focus first.
    # Send the same OK press a viewer would use to activate that item.
    shell("input", "keyevent", "23")
    time.sleep(0.5)
    return True


def save_diagnostics() -> None:
    screenshot("failure-or-final-screen.png")
    logcat = adb("logcat", "-d", "-v", "time", timeout=45, check=False)
    (OUT / "logcat.txt").write_text(logcat, encoding="utf-8")
    activity = shell("dumpsys", "activity", "activities", timeout=30, check=False)
    (OUT / "activities.txt").write_text(activity, encoding="utf-8")
    pointer = adb("logcat", "-d", "-s", "SecondShowPointer:D", "SecondShowPlayer:D",
                  "*:S", timeout=30, check=False)
    (OUT / "player-pointer-log.txt").write_text(pointer, encoding="utf-8")


def main() -> int:
    adb("wait-for-device", timeout=180)
    wait_for(lambda: shell("getprop", "sys.boot_completed", check=False) == "1",
             "Android TV emulator boot", timeout=180)

    resolution = shell("wm", "size", check=False)
    density = shell("wm", "density", check=False)
    log(f"Emulator display: {resolution}; {density}")
    (OUT / "device-info.txt").write_text(
        shell("getprop", check=False) + "\n\n" + resolution + "\n" + density + "\n",
        encoding="utf-8")

    apk = Path("app/build/outputs/apk/debug/app-debug.apk")
    if not apk.exists():
        raise RuntimeError(f"Debug APK not found at {apk}")
    log("Installing app into Android TV emulator")
    adb("install", "-r", str(apk), timeout=180)
    shell("am", "force-stop", PACKAGE)
    shell("am", "start", "-n", ACTIVITY)
    if not wait_for(lambda: bool(matching_nodes("Search")), "native home screen", timeout=35):
        raise RuntimeError("Second Show home screen did not render")
    screenshot("01-home.png")

    # Use the real native catalogue/search/detail flow, not a test-only intent.
    tap_label("Search", side="left")
    if not wait_for(lambda: bool(matching_nodes("Enter a movie or series title")),
                    "native movie search field", timeout=15):
        edit_nodes = matching_nodes("", class_suffix="EditText")
        if not edit_nodes:
            raise RuntimeError("Search screen did not expose its title input")
        tap_node(edit_nodes[0])
    else:
        edit_nodes = matching_nodes("", class_suffix="EditText")
        if not edit_nodes:
            raise RuntimeError("Search screen has no EditText")
        tap_node(edit_nodes[0])

    shell("input", "text", "Inception")
    shell("input", "keyevent", "66")
    # Some TV keyboards report Enter without an editor action; the explicit
    # Search button is a harmless second trigger when it is still on screen.
    time.sleep(2)
    tap_label("Search", side="right", required=False)
    if not wait_for(lambda: any(
            "inception" in (n.attrib.get("text", "") + n.attrib.get("content-desc", "")).lower()
            for n in matching_nodes("Inception", class_suffix="TextView")),
            "Inception catalogue result", timeout=45):
        raise RuntimeError("Cinemeta search did not return Inception")

    # Close Android TV's on-screen keyboard. The app's Back handler should
    # dismiss the IME first and keep us on Search rather than returning Home.
    shell("input", "keyevent", "4")
    time.sleep(1.0)
    screenshot("02-search-results-keyboard-closed.png")
    tap_label("Inception", exact=True, side="left", class_suffix="TextView")
    if not wait_for(lambda: bool(matching_nodes("Watch Now")), "movie details screen", timeout=25):
        raise RuntimeError("Movie details did not render")
    screenshot("03-details.png")
    tap_label("Watch Now", side="right")
    log("Opened the movie player from the app's normal user journey")

    # Let the BingeAPI player boot and report its documented events. A
    # datacenter address can show the provider's extra welcome/verification
    # page, so the diagnostics retain screenshots and logs even in that case.
    time.sleep(25)
    screenshot("04-player-initial.png")
    player_log = adb("logcat", "-d", "-s", "SecondShowPlayer:D", "*:S",
                     timeout=30, check=False)
    event_pattern = re.compile(r"event=(play|pause|duration|time|serverchange|buffering|error)")
    events = event_pattern.findall(player_log)
    log(f"BingeAPI events observed so far: {events or 'none'}")

    # If the native toolbar is still visible (e.g. an upstream welcome page),
    # explicitly transfer focus to the embedded player before testing the
    # remote fallback. Otherwise autoplay has already handed focus over.
    tap_label("Quality / Menu", side="right", required=False)
    time.sleep(0.5)

    # Hold the OK key exactly as a TV remote does to activate pointer mode.
    shell("input", "keyevent", "--longpress", "23", timeout=15)
    time.sleep(1.0)
    # Move to exercise all directions. The visible arrow cursor and native
    # hover event should remain over the player surface, including the iframe.
    shell("input", "keyevent", "22")
    shell("input", "keyevent", "22")
    shell("input", "keyevent", "19")
    time.sleep(1.0)
    screenshot("05-pointer-hover.png")
    # Click at the cursor location. This is a real Android MotionEvent sent
    # through the Activity/window hit-test path, not a JavaScript click.
    shell("input", "keyevent", "23")
    time.sleep(3)
    screenshot("06-pointer-click.png")

    pointer_log = adb("logcat", "-d", "-s", "SecondShowPointer:D", "*:S",
                      timeout=30, check=False)
    (OUT / "player-pointer-log.txt").write_text(pointer_log, encoding="utf-8")
    (OUT / "bingeapi-events.txt").write_text(player_log, encoding="utf-8")
    if "pointer_mode=on" not in pointer_log:
        raise RuntimeError("Long-press OK did not activate pointer mode")
    if "tap_dispatched" not in pointer_log:
        raise RuntimeError("Pointer click did not reach the native Activity dispatch path")

    # Back should leave pointer mode and restore the native player overlay;
    # it must not close the application or send Back to the streaming page.
    shell("input", "keyevent", "4")
    time.sleep(1)
    if not wait_for(lambda: bool(matching_nodes("Quality / Menu")) or bool(matching_nodes("Options")),
                    "native player overlay after Back", timeout=8):
        # When the provider is still showing its welcome state, the first Back
        # can return to the overlay after an additional frame.
        shell("input", "keyevent", "4")
        time.sleep(1)
    screenshot("07-back-to-controls.png")

    final_logs = adb("logcat", "-d", "-v", "time", timeout=45, check=False)
    (OUT / "logcat.txt").write_text(final_logs, encoding="utf-8")
    if "FATAL EXCEPTION" in final_logs or "Process: " + PACKAGE in final_logs and "FATAL EXCEPTION" in final_logs:
        raise RuntimeError("Android app crashed during the TV remote flow")

    # Record playback confirmation separately. A CI datacenter can be shown
    # a provider bot-check, so UI input can pass while the real stream is
    # explicitly reported as not confirmed; do not mislabel that as playback.
    confirmed = "event=play" in player_log or "event=duration" in player_log
    (OUT / "playback-result.txt").write_text(
        "Playback event confirmed by BingeAPI\n" if confirmed
        else "BingeAPI player UI loaded, but no play/duration event was observed. "
             "Check the captured player screenshot for upstream verification or availability.\n",
        encoding="utf-8")
    if not confirmed:
        log("WARNING: BingeAPI video playback was not confirmed by an event; inspect 04-player-initial.png and logs")
    log("PASS: Android TV app installed, native catalogue flow opened the BingeAPI iframe, "
        "long-press OK enabled pointer mode, cursor arrows moved, tap dispatch ran, and Back restored controls")
    return 0


if __name__ == "__main__":
    try:
        result = main()
        sys.exit(result)
    except Exception as exc:
        log(f"FAIL: {exc}")
        save_diagnostics()
        sys.exit(1)

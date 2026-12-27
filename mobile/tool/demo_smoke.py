"""Exercise a fresh demo APK on a disposable Android emulator via adb."""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "pl.schoolalarm.mobile.demo"
ACTIVITY = f"{PACKAGE}/pl.schoolalarm.mobile.MainActivity"
DUMP = "/data/local/tmp/alarm-ui.xml"


def adb(*args):
    return subprocess.check_output(["adb", *map(str, args)], timeout=20)


def find(label, scroll=False):
    labels = []
    for attempt in range(6):
        time.sleep(0.6)
        try:
            adb("shell", "rm", "-f", DUMP)
            adb("shell", "uiautomator", "dump", DUMP)
            root = ET.fromstring(adb("exec-out", "cat", DUMP))
        except (ET.ParseError, subprocess.SubprocessError) as error:
            print(f"UI dump unavailable: {error}", flush=True)
            continue
        labels = []
        for node in root.iter("node"):
            text = node.get("content-desc") or node.get("text", "")
            if not text:
                continue
            labels.append(text)
            if label in text and node.get("enabled") == "true":
                x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
                if 0 <= y1 < y2 <= 1560 and x1 < x2:
                    return (x1 + x2) // 2, (y1 + y2) // 2
        if scroll and attempt in (2, 4):
            adb("shell", "input", "swipe", 360, 1190, 360, 610, 400)
    raise RuntimeError(f"Could not find {label!r}. Visible labels: {labels}")


def tap(label):
    print(f"Tap {label}", flush=True)
    adb("shell", "input", "tap", *find(label, scroll=True))


def screenshot(name):
    (output / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def run():
    adb("shell", "wm", "size", "720x1600")
    adb("shell", "wm", "density", 260)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "settings", "put", "system", "screen_off_timeout", 1800000)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Wybierz rolę")
    screenshot("welcome")
    tap("Wybierz rolę")
    tap("Nauczyciel")
    tap("Potwierdzam poprawność podanych danych")
    tap("Dołącz testowo")
    find("Brak alarmu")
    screenshot("teacher")
    tap("Symuluj alarm")
    tap("Zobacz jako uczeń")
    find("Zobacz jako nauczyciel")
    find("Alarm testowy")
    screenshot("student")
    tap("Zobacz jako nauczyciel")
    tap("Odwołaj alarm")
    find("Alarm odwołany")
    screenshot("cancelled")

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Nauczyciel")
    find("Brak alarmu")
    print("Teacher restored with no active drill.")


if __name__ == "__main__":
    output = Path(sys.argv[1])
    output.mkdir(parents=True, exist_ok=True)
    try:
        run()
    except Exception:
        screenshot("failure")
        raise

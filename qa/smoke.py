"""Exercise Fieldnote's public UI on an isolated Android emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial = sys.argv[1]
if not serial.startswith("emulator-"):
    raise SystemExit("Pass the test emulator serial")


def adb(*args):
    return subprocess.check_output(["adb", "-s", serial, *args], encoding="utf-8", errors="replace")


def nodes():
    adb("shell", "uiautomator", "dump", "/data/local/tmp/fieldnote-ui.xml")
    return ET.fromstring(adb("shell", "cat", "/data/local/tmp/fieldnote-ui.xml")).iter("node")


def find(label, tap=False):
    for attempt in range(10):
        elements = list(nodes())
        for node in elements:
            if label in (node.get("text"), node.get("content-desc")):
                if tap:
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                    time.sleep(.4)
                return
        size = adb("shell", "wm", "size")
        width, height = map(int, re.findall(r"(\d+)x(\d+)", size)[-1])
        top, bottom = int(height * .26), int(height * .77)
        begin, end = (bottom, top) if attempt < 5 else (top, bottom)
        adb("shell", "input", "swipe", str(width//2), str(begin), str(width//2), str(end), "350")
    raise AssertionError((label, [n.get("text") for n in elements if n.get("text")]))


if __name__ == '__main__':
    find("Explore an example evening", True)
    find("Why now?", True)
    find("Around this moment")
    adb("shell", "input", "keyevent", "4")
    find("Timeline", True)
    find("Walk home")
    find("Chat", True)
    find("Why did this check-in happen?", True)
    find("Around this moment")
    find("Your day", True)
    find("Exit example", True)
    find("Your first moment")
    print("Passed onboarding, example, evidence, timeline, chat investigation and example isolation.")

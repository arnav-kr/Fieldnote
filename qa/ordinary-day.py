"""Run from onboarding on an empty emulator installation with usage access granted."""
import re
import time
from smoke import adb, find, nodes


def fill(index, value):
    fields = [node for node in nodes() if node.get("class") == "android.widget.EditText"]
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", fields[index].get("bounds")))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    adb("shell", "input", "keycombination", "113", "29")
    adb("shell", "input", "text", value.replace(" ", "%s"))
    adb("shell", "input", "keyevent", "4")


def launch():
    adb("shell", "am", "start", "-W", "-n", "dev.fieldnote.companion/dev.fieldnote.MainActivity")


find("Set up my companion", True)
fill(0, "Notice long phone sessions")
find("Explore first, connect later", True)
find("Connections", True)
fill(1, "1")
find("Start monitoring", True)
find("Pause monitoring")
adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
time.sleep(75)
launch()
adb("shell", "input", "keyevent", "4")
find("Why now?", True)
find("Around this moment")
find("Correct this episode", True)
adb("shell", "input", "text", "Setting%sup%smy%sphone")
adb("shell", "input", "keyevent", "4")
find("Save correction", True)
find("Ask about this moment", True)
find("Send", True)
deadline = time.monotonic() + 15
while time.monotonic() < deadline:
    if any("Your correction: Setting up my phone" in node.get("text", "") for node in nodes()):
        break
else:
    raise AssertionError("Follow-up answer did not display the correction")
print("Real app usage produced a finding, inspectable evidence and a correction-aware offline answer.")

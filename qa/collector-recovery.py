"""Exercise OS restart of the foreground collector on an isolated emulator."""
import time
from xml.etree import ElementTree
from smoke import adb, find

package = "dev.fieldnote.companion"
settings = "com.android.settings"


def wait_for(read, timeout=60):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        value = read()
        if value:
            return value
        time.sleep(1)
    raise AssertionError("Timed out waiting for " + read.__name__)


def settings_session():
    tree = ElementTree.fromstring(adb("shell", "run-as", package, "cat", "shared_prefs/companion.xml"))
    app = tree.find("./string[@name='usagePackage']")
    since = tree.find("./long[@name='usageSince']")
    return since.get("value") if app is not None and app.text == settings and since is not None else None


find("Set up my companion", True)
find("Explore first, connect later", True)
find("Connections", True)
find("Start monitoring", True)
find("Pause monitoring")
adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
start = int(wait_for(settings_session))
pid = adb("shell", "pidof", package).strip()
assert pid.isdigit()
adb("shell", "run-as", package, "kill", "-9", pid)
adb("shell", "input", "keyevent", "KEYCODE_HOME")


def recovered():
    query = f"SELECT COUNT(*) FROM event WHERE source='app' AND start={start} AND end>start AND detail='{settings}';"
    count = adb("shell", "run-as", package, "sqlite3", "databases/fieldnote.db", '"' + query + '"').strip()
    if count == "1":
        return True
    assert count == "0", "Session recorded more than once"
    return False


wait_for(recovered, 120)
assert adb("shell", "pidof", package).strip() != pid
print("Android restarted the collector and the interrupted Settings session was recorded exactly once.")

adb("shell", "am", "start", "-W", "-n", package + "/dev.fieldnote.MainActivity")
find("Connections", True)
find("Pause monitoring", True)
find("Start monitoring")
pause_start = int(adb("shell", "date", "+%s%3N").strip())
adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
time.sleep(2)
adb("shell", "am", "start", "-W", "-n", package + "/dev.fieldnote.MainActivity")
find("Start monitoring", True)
find("Pause monitoring")
time.sleep(7)
query = f"SELECT COUNT(*) FROM event WHERE source='app' AND start>={pause_start} AND detail='{settings}';"
count = adb("shell", "run-as", package, "sqlite3", "databases/fieldnote.db", '"' + query + '"').strip()
assert count == "0", "A session occurring entirely during a deliberate pause was imported"
print("Resuming after a deliberate pause excluded the Settings session that occurred during the pause.")

"""Verify a tagged alpha installation on a disposable emulator after an in-place update."""
import re
import subprocess
import sys

serial, apk = sys.argv[1:]
if not re.fullmatch(r"emulator-\d+", serial):
    raise SystemExit("Use a disposable emulator with the tagged alpha installed")
package = "dev.fieldnote.companion"


def adb(*args, data=None):
    return subprocess.run(["adb", "-s", serial, *args], input=data, text=True,
                          capture_output=True, check=True).stdout.strip()


def sql(statement):
    return adb("shell", "run-as", package, "sqlite3", "databases/fieldnote.db", data=statement)


assert sql("PRAGMA user_version;") == "2"
adb("shell", "am", "force-stop", package)
sql("""BEGIN;
INSERT INTO event VALUES(101,'location',1,2,'Walk',0,'',3);
INSERT INTO event VALUES(102,'note',1,2,'Tram',0,'Episode 101',4);
INSERT INTO chat VALUES(101,'assistant','Earlier finding','101','{"operation":"trace_sequence"}');
COMMIT;""")
prefs = """<map><string name="goal">Preserve this goal</string>
<string name="grants">{"synthetic-upgrade-grant":{"days":1}}</string></map>"""
adb("shell", "run-as", package, "mkdir", "-p", "shared_prefs")
adb("shell", "run-as", package, "tee", "shared_prefs/companion.xml", data=prefs)
assert "Success" in adb("install", "-r", apk)
adb("shell", "am", "start", "-W", "-n", package + "/dev.fieldnote.MainActivity")
assert sql("PRAGMA user_version;") == "3"
assert sql("SELECT title FROM event WHERE id=101;") == "Walk"
assert sql("SELECT title||'/'||detail FROM event WHERE id=102;") == "Tram/Episode 101"
assert sql("SELECT evidence FROM chat WHERE id=101;") == "101"
assert sql("SELECT COUNT(*) FROM source_state;") == "0"
stored = adb("shell", "run-as", package, "cat", "shared_prefs/companion.xml")
assert "Preserve this goal" in stored and "synthetic-upgrade-grant" in stored
print("Upgrade preserved the event, linked correction, chat evidence, goal and stored grant.")

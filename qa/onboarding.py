"""Exercise first use without pregranted usage access on an empty emulator."""
from smoke import adb, find, nodes

find("Set up my companion", True)
find("What matters to you?")
find("Understand my phone habits", True)
find("Start monitoring")
find("Start monitoring", True)
find("What matters to you?")
assert "Pause monitoring" not in [n.get("text") for n in nodes()]
find("Explore first, connect later", True)
find("Your first moment")
find("Connections", True)
find("Your monitor")
find("Understand my phone habits")
print("Goal choice persisted, missing usage access blocked monitoring, and skip opened Your day.")

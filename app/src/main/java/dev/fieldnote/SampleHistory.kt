package dev.fieldnote

import java.time.ZoneId

/** Sample mode feeds the same screens as the journal and never writes these records to it. */
internal fun sampleHistory(now:Long):List<Event> = demoWorld(now) // one sample person for every screen (DemoWorld.kt)

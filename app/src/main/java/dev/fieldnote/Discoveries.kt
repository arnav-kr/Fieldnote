package dev.fieldnote

import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.abs

/*
 * Discover: findings a person couldn't guess, always comparing their own days and hours.
 * Pure functions over journal events, so they run the same on sample data, on the phone and in tests.
 */

enum class Goal(val label: String, val outcome: String, val unit: String, val higherIsBetter: Boolean) {
    FOCUS("More room for focus", "phone unlocks", "unlocks", false),
    SLEEP("Better sleep", "sleep", "h", true),
    MOVE("Find time to move", "steps", "steps", true),
}

fun goalOf(text: String): Goal {
    val g = text.lowercase()
    return when {
        listOf("sleep", "tired", "rest", "bed", "energy").any { it in g } -> Goal.SLEEP
        listOf("move", "walk", "step", "active", "fit").any { it in g } -> Goal.MOVE
        else -> Goal.FOCUS
    }
}

private fun inDay(events: List<Event>, day: LocalDate, zone: ZoneId, fromHour: Double = 4.0, toHour: Double = 28.0): List<Event> {
    val w = dayWindow(day, zone)
    val a = w.first + ((fromHour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong()
    val b = w.first + ((toHour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong()
    return events.filter { it.start in a until b }
}

/** Longest stretch between 9 am and 9 pm with no unlock and no app open, in minutes. Null if the phone wasn't seen that day. */
fun longestPhoneFree(events: List<Event>, day: LocalDate, zone: ZoneId): Double? {
    val w = dayWindow(day, zone)
    val a = w.first + 5 * 60 * MIN; val b = w.first + 17 * 60 * MIN // 9 am and 9 pm
    val busy = events.filter { (it.source == "pickup" || it.source == "app") && it.end >= a && it.start <= b }
        .map { maxOf(it.start, a) to minOf(maxOf(it.end, it.start), b) }.sortedBy { it.first }
    if (busy.isEmpty()) return null
    var best = 0L; var cursor = a
    busy.forEach { (s, e) -> best = maxOf(best, s - cursor); cursor = maxOf(cursor, e) }
    best = maxOf(best, b - cursor)
    return best.toDouble() / MIN
}

/** The goal's number for one day. */
fun goalValue(goal: Goal, events: List<Event>, days: List<DaySignals>, index: Int, zone: ZoneId): Double? = when (goal) {
    Goal.FOCUS -> days[index].values[Signal.PICKUPS]
    Goal.SLEEP -> days[index].values[Signal.SLEEP]
    Goal.MOVE -> days[index].values[Signal.STEPS]
}

/* ---------------------------------------------------------------- what helps / what hurts */

data class Lever(val name: String, val effect: Double, val goal: Goal, val base: Double, val withDays: Int, val withoutDays: Int, val agreeDays: Int) {
    val helps get() = if (goal.higherIsBetter) effect > 0 else effect < 0
    val relative get() = if (base == 0.0) 0.0 else abs(effect) / base
    /** "+1 h 30 min sleep", "24% fewer unlocks", "+1,449 steps". */
    val amount get() = when (goal) {
        Goal.SLEEP -> (if (effect > 0) "+" else "−") + spanText(abs(effect) * 60) + " sleep"
        Goal.MOVE -> (if (effect > 0) "+" else "−") + "%,d steps".format(abs(effect).toInt())
        Goal.FOCUS -> "${(relative * 100).toInt()}% ${if (effect < 0) "fewer" else "more"} unlocks"
    }
}

private data class Factor(val name: String, val test: (Int) -> Boolean?)

/** Each habit's link to the goal: average on days with it minus days without. Needs 3+ days on each side. */
fun goalLevers(goal: Goal, events: List<Event>, days: List<DaySignals>, zone: ZoneId): List<Lever> {
    val social = setOf("Instagram", "YouTube", "Snapchat", "Reels", "Facebook", "X", "Twitter", "ShareChat", "Moj")
    fun walkedEarly(i: Int): Boolean? = inDay(events, days[i].day, zone, 4.0, 10.0).filter { it.source == "steps" }.sumOf { it.value }.let { if (events.none { it.source == "steps" }) null else it >= 800 }
    fun lateNight(i: Int): Boolean? = days.getOrNull(i)?.values?.get(Signal.LATE_PHONE)?.let { it >= 45 }
    fun shortSleep(i: Int): Boolean? = days.getOrNull(i)?.values?.get(Signal.SLEEP)?.let { it < 6.0 }
    fun socialFirst(i: Int): Boolean? {
        // Social apps within 30 minutes of waking (the sleep that ended this morning).
        val wake = events.filter { it.source == "sleep" && it.end > it.start && dayOf(it.end, zone) == days[i].day }.maxOfOrNull { it.end } ?: return null
        return events.any { it.source == "app" && it.title in social && it.start in wake..wake + 30 * MIN }
    }
    val factors = buildList {
        add(Factor("Walking before 10 am") { walkedEarly(it) })
        if (goal == Goal.SLEEP) add(Factor("Phone after 11 pm for 45+ min") { lateNight(it) })
        else {
            add(Factor("A short night before (under 6 h)") { shortSleep(it - 1) })
            add(Factor("Phone after 11 pm the night before") { lateNight(it - 1) })
        }
        add(Factor("Social apps in the first 30 min after waking") { socialFirst(it) })
    }
    val values = days.indices.map { goalValue(goal, events, days, it, zone) }
    return factors.mapNotNull { f ->
        val with = days.indices.filter { values[it] != null && f.test(it) == true }
        val without = days.indices.filter { values[it] != null && f.test(it) == false }
        if (with.size < 3 || without.size < 3) return@mapNotNull null
        val a = with.map { values[it]!! }.average(); val b = without.map { values[it]!! }.average()
        val agree = with.count { if (a > b) values[it]!! > b else values[it]!! < b }
        Lever(f.name, a - b, goal, b, with.size, without.size, agree)
    }.filter { it.relative >= if (goal == Goal.SLEEP) 0.04 else 0.08 }.sortedByDescending { it.relative }
        // Two habits that always happen together say the same thing twice: keep the first.
        .fold(listOf<Lever>()) { kept, l -> if (kept.any { k -> k.withDays == l.withDays && abs(k.effect - l.effect) < abs(l.effect) * 0.02 }) kept else kept + l }
}

/* ---------------------------------------------------------------- the app that starts long nights */

data class Gateway(val app: String, val nights: Int, val longNights: Int, val medianMinutes: Int)

/** Late-night phone runs (10:30 pm to 3 am; gaps under 10 min joined), grouped by the app that opened them. */
fun gatewayApps(events: List<Event>, zone: ZoneId, longMinutes: Int = 45): List<Gateway> {
    val late = events.filter { it.source == "app" && it.end > it.start }.filter {
        val h = java.time.Instant.ofEpochMilli(it.start).atZone(zone).toLocalTime()
        h.hour >= 22 && h.minute >= 30 || h.hour >= 23 || h.hour < 3
    }.sortedBy { it.start }
    val runs = mutableListOf<MutableList<Event>>()
    late.forEach { e -> val r = runs.lastOrNull(); if (r != null && e.start - r.maxOf { it.end } <= 10 * MIN) r += e else runs += mutableListOf(e) }
    return runs.groupBy { it.first().title }.mapNotNull { (app, list) ->
        if (list.size < 3) return@mapNotNull null
        val lengths = list.map { r -> ((r.maxOf { it.end } - r.first().start) / MIN).toInt() }.sorted()
        Gateway(app, list.size, lengths.count { it >= longMinutes }, lengths[lengths.size / 2])
    }.sortedByDescending { it.longNights.toDouble() / it.nights }
}

/* ---------------------------------------------------------------- what a short night costs tomorrow */

data class NextDay(val shortNights: Int, val pickupsChange: Double?, val stepsChange: Double?)

/** After nights under 6 h vs other nights: % change in the next day's pickups and steps. */
fun nextDayCost(days: List<DaySignals>): NextDay? {
    val pairs = days.indices.drop(1).mapNotNull { i -> days[i - 1].values[Signal.SLEEP]?.let { it to days[i] } }
    val short = pairs.filter { it.first < 6.0 }.map { it.second }; val rest = pairs.filter { it.first >= 6.0 }.map { it.second }
    if (short.size < 3 || rest.size < 3) return null
    fun change(sig: Signal): Double? {
        val a = short.mapNotNull { it.values[sig] }; val b = rest.mapNotNull { it.values[sig] }
        if (a.size < 3 || b.size < 3 || b.average() == 0.0) return null
        return (a.average() - b.average()) / b.average() * 100
    }
    return NextDay(short.size, change(Signal.PICKUPS), change(Signal.STEPS))
}

/* ---------------------------------------------------------------- your calmest hours */

/** Average pickups per hour of the day (index 0 = midnight), over days that had any. */
fun pickupsByHour(events: List<Event>, zone: ZoneId): DoubleArray? {
    val pickups = events.filter { it.source == "pickup" }
    val dayCount = pickups.map { dayOf(it.start, zone) }.distinct().size
    if (dayCount < 5) return null
    val out = DoubleArray(24)
    pickups.forEach { out[java.time.Instant.ofEpochMilli(it.start).atZone(zone).hour] += 1.0 }
    return DoubleArray(24) { out[it] / dayCount }
}

/** The best and worst 2-hour blocks between 8 am and 10 pm: start hour and pickups per hour. */
fun calmestHours(byHour: DoubleArray): Pair<Pair<Int, Double>, Pair<Int, Double>> {
    val blocks = (8..20).map { h -> h to (byHour[h] + byHour[h + 1]) / 2 }
    return blocks.minBy { it.second } to blocks.maxBy { it.second }
}

fun hourText(h: Int) = when { h == 0 -> "12 am"; h < 12 -> "$h am"; h == 12 -> "12 pm"; else -> "${h - 12} pm" }

/* ---------------------------------------------------------------- sample data with these habits planted */

/**
 * 28 days for the Discover demo. Planted: a calm early afternoon (few unlocks 1-3 pm) and a busy 8-10 pm; late nights that
 * start with Instagram run long, ones that start with WhatsApp don't; short nights follow long Instagram nights and
 * bring ~30% more unlocks and slightly more steps the next day; days with a morning walk have longer phone-free stretches.
 */
fun discoverSampleEvents(lastDay: LocalDate, zone: ZoneId, days: Int = 28, seed: Long = 3): List<Event> {
    val rnd = Random(seed)
    val out = mutableListOf<Event>()
    var shortBefore = false
    var wakeAt: Long? = null
    for (i in 0 until days) {
        val day = lastDay.minusDays((days - 1 - i).toLong())
        val w = dayWindow(day, zone)
        val at = { hour: Double -> w.first + ((hour - DAY_STARTS_AT_HOUR) * 60 * MIN).toLong() }
        val walk = rnd.nextDouble() < 0.55
        val tired = shortBefore
        // Morning: wake, sometimes social apps straight away, sometimes a walk.
        val wake = wakeAt ?: at(6.5)
        val socialMorning = !walk && rnd.nextDouble() < 0.6
        if (socialMorning) out += Event("app", wake + 4 * MIN, wake + 22 * MIN, "Instagram")
        if (walk) repeat(6) { b -> val s = wake + 40 * MIN + b * 5 * MIN; out += Event("steps", s, s + 5 * MIN - 1, "Steps", 260.0, "sample") }
        // Unlocks by hour: calm 9-11, busy 3-5 pm; more when tired, fewer after a walk.
        val rate = mapOf(8 to 7.0, 9 to 8.0, 10 to 7.0, 11 to 6.0, 12 to 5.0, 13 to 2.0, 14 to 2.5, 15 to 4.5, 16 to 6.0, 17 to 6.0, 18 to 7.0, 19 to 8.0, 20 to 11.0, 21 to 11.0)
        rate.forEach { (h, r) ->
            val n = (r * (if (tired) 1.3 else 1.0) * (if (walk && h < 12) 0.6 else 1.0) * (if (socialMorning) 1.25 else 1.0) + rnd.nextDouble() * 1.5).toInt()
            repeat(n) { val t = at(h + rnd.nextDouble()); out += Event("pickup", t, t, "Phone unlocked", 1.0) }
            if (h in setOf(10, 14, 16, 19)) { val s = at(h + .3); out += Event("app", s, s + (8 + rnd.nextInt(12)) * MIN, listOf("WhatsApp", "YouTube", "Instagram", "Chrome")[rnd.nextInt(4)]) }
        }
        // Daytime steps: a little MORE after a short night (the sleep-movement trade-off, Leota 2025).
        repeat(10) { b -> val s = at(11.0 + b); out += Event("steps", s, s + 5 * MIN - 1, "Steps", (if (tired) 520.0 else 440.0) + rnd.nextInt(80), "sample") }
        // Late night: who opens it decides how long it runs.
        val opener = listOf("Instagram", "Instagram", "WhatsApp", "YouTube", "WhatsApp")[rnd.nextInt(5)]
        val minutes = when (opener) { "Instagram" -> if (rnd.nextDouble() < 0.75) 55 + rnd.nextInt(30) else 20; "YouTube" -> 18 + rnd.nextInt(22); else -> 8 + rnd.nextInt(10) }
        val ls = at(23.0 + rnd.nextDouble() * .4)
        out += Event("app", ls, ls + minutes * MIN, opener)
        val bed = ls + (minutes + 10) * MIN
        val sleep = (if (minutes >= 45) 5.4 else 7.0) + (rnd.nextDouble() - .5) * .6
        out += Event("sleep", bed, bed + (sleep * 60 * MIN).toLong(), "Sleep", detail = "sample")
        shortBefore = sleep < 6.0
        wakeAt = bed + (sleep * 60 * MIN).toLong()
    }
    return out.mapIndexed { i, e -> e.copy(id = -70_000L - i, seen = e.end) }.sortedBy { it.start }
}

/** The three built-in goals, as written in setup and on the You page. */
val presetGoals = listOf("Make more room for focus", "Understand my tired days", "Find time to move")

/** A goal the person wrote themselves (blank or a preset is not custom). */
fun isCustomGoal(text: String) = text.isNotBlank() && text.trim() !in presetGoals

/** Discover's goal chips: Focus, Sleep, Move, then the person's own goal if they wrote one. Pairs of label and goal text. */
fun goalChips(custom: String): List<Pair<String, String>> =
    listOf("Focus" to presetGoals[0], "Sleep" to presetGoals[1], "Move" to presetGoals[2]) +
        (if (isCustomGoal(custom)) listOf(shortGoal(custom.trim()) to custom.trim()) else emptyList())

/** A chip-sized version of a written goal. */
fun shortGoal(text: String) = if (text.length <= 22) text else text.take(21).trimEnd() + "…"

/** What Discover says it measures for a written goal. */
fun customGoalNote(text: String): String = when (goalOf(text)) {
    Goal.SLEEP -> "Momo follows this through your sleep and tired days."
    Goal.MOVE -> "Momo follows this through your steps and active days."
    Goal.FOCUS -> "Momo follows this through phone unlocks and calm hours."
}

/* ---------------------------------------------------------------- goal plans (IF → THEN) */

/** One IF → THEN plan: the cue, the action, why it fits (from the person's own pattern) and a heading line. */
data class GoalPlan(val cue: String, val action: String, val why: String, val kicker: String)

/**
 * Hand-written plans for each goal, picked by the goal's strongest pattern in the person's data. A goal written in
 * their own words uses the closest built-in goal's plans and is quoted in the heading.
 */
fun goalPlan(goal: Goal, lever: Lever?, gateway: String?, calmStartHour: Int? = null, custom: String = ""): GoalPlan {
    val name = lever?.name.orEmpty()
    val seen = lever?.let { "Seen on ${it.withDays} days: ${it.amount}." }.orEmpty()
    val app = gateway ?: "my phone"
    val (cue, action, why) = when (goal) {
        Goal.SLEEP -> when {
            name.startsWith("Phone after 11") -> Triple("it's 11 pm and I open $app", "it goes on the charger across the room and I read for 10 minutes",
                "Your late phone nights cost you sleep. $seen")
            name.startsWith("Walking") -> Triple("I get home from college", "I walk for 15 minutes before dinner",
                "Your walking days come with better nights. $seen")
            name.startsWith("Social apps") -> Triple("it's 10:30 pm", "I set tomorrow's alarm and leave my phone outside the bedroom",
                "Mornings that start on social apps follow shorter nights. $seen")
            else -> Triple("it's 11:15 pm", "lights off, phone face down across the room", "A fixed wind-down time is the simplest way to protect sleep.")
        }
        Goal.MOVE -> when {
            name.startsWith("Walking") -> Triple("I finish breakfast", "I walk the long way to the bus stop, about 10 minutes",
                "Your early-walk days end with more steps overall. $seen")
            name.startsWith("A short night") -> Triple("I slept under 6 hours", "I skip the heavy workout but still walk to lunch and back",
                "After short nights your steps drop. A small walk keeps the streak. $seen")
            name.startsWith("Phone after 11") -> Triple("I was on my phone past 11 last night", "I go for a 15-minute walk before my first class",
                "Late phone nights come with fewer steps the next day. $seen")
            name.startsWith("Social apps") -> Triple("I wake up", "I walk for 10 minutes before I open social apps",
                "Mornings that start with scrolling come with fewer steps. $seen")
            else -> Triple("classes end for the day", "I walk to the gym or take a 20-minute walk before heading home",
                "Your gym days are your highest-step days.")
        }
        Goal.FOCUS -> when {
            name.startsWith("Social apps") -> Triple("I wake up", "social apps stay closed until after breakfast",
                "Mornings that start on social apps come with more unlocks all day. $seen")
            name.startsWith("Phone after 11") -> Triple("it's 11 pm", "my phone charges outside my room, so tomorrow starts calmer",
                "Late phone nights come with more unlocks the next day. $seen")
            name.startsWith("A short night") -> Triple("I slept under 6 hours", "my phone stays in my bag for the first class",
                "After short nights you reach for your phone more. $seen")
            name.startsWith("Walking") -> Triple("I'm about to start studying", "I walk for 10 minutes first, phone in my pocket",
                "Days with an early walk come with fewer unlocks. $seen")
            calmStartHour != null -> Triple("it's ${hourText(calmStartHour)}", "I do my hardest work with my phone face down",
                "That's when your phone is naturally quietest.")
            else -> Triple("I sit down to study", "my phone goes face down in another room for 45 minutes", "Out of sight is the easiest way to fewer unlocks.")
        }
    }
    val kicker = when {
        isCustomGoal(custom) -> "For your goal “${custom.trim()}”"
        lever != null -> "From your strongest pattern: ${lever.name.lowercase()}"
        else -> when (goal) { Goal.SLEEP -> "A starting plan for better sleep"; Goal.MOVE -> "A starting plan to move more"; Goal.FOCUS -> "A starting plan for focus" }
    }
    return GoalPlan(cue, action, why.trim(), kicker)
}

package dev.fieldnote

import kotlin.math.max

/*
 * The research behind each card. The app shows one plain sentence; tapping "Science" opens these four lines.
 * The PDF report uses `model` as its section title, e.g. "Bedtime consistency (Sleep Regularity Index, Phillips 2017)".
 */
enum class Evidence(val label: String) { STRONG("Strong"), MEDIUM("Medium"), EARLY("Early") }

data class Science(
    val key: String,
    val title: String,      // plain name a person understands
    val model: String,      // the named method or law, with author and year
    val plain: String,      // in plain words
    val measured: String,   // what Fieldnote measured
    val found: String,      // what studies found, with size
    val limits: String,
    val evidence: Evidence,
) {
    val reportHeading get() = "$title ($model)"
}

object Sciences {
    val TWIN = Science("twin", "Your digital twin", "personal-baseline drift, Bio360, Karnati, Mukherjee and Dasiga 2026",
        "Your twin is you on a normal week. We warn you when you move away from it for 3 days or more.",
        "8 daily numbers. Your normal is the 14 days before. We score how far each day is from it and only count changes that last 3 days.",
        "Bio360 (IEEE ICHI 2026) proposes this design for early warning from wearables.",
        "A design from a research paper, not a medical test. It compares you only with yourself.",
        Evidence.EARLY)

    val REGULARITY = Science("regularity", "Bedtime consistency", "Sleep Regularity Index, Phillips 2017",
        "Going to bed at the same time matters as much as how long you sleep.",
        "Your bedtimes over the last 14 nights.",
        "In 60,977 people, the most regular sleepers had 20–48% lower risk of early death than the least regular (Windred 2024).",
        "A watch guesses when you fell asleep; it is not a sleep lab.",
        Evidence.STRONG)

    val LATE_PHONE = Science("latephone", "Staying up on the phone", "bedtime procrastination, Kroese 2014",
        "Going to bed later than you meant to, with nothing stopping you, is common and linked to less sleep.",
        "Phone use after 11 pm, compared with your sleep that night.",
        "People who put off bedtime more often slept less and felt more tired (Kroese 2014).",
        "Phone time is a clue, not proof of why you slept late.",
        Evidence.MEDIUM)

    val IF_THEN = Science("ifthen", "Turning tips into plans", "implementation intentions, Gollwitzer 1999",
        "A plan that says when and what (\"if it's 11 pm, then the phone goes on the charger\") works better than a wish.",
        "Your best days and worst days for your goal, and what was different.",
        "Across 94 studies, if-then plans clearly raised how often people followed through (Gollwitzer and Sheeran 2006).",
        "The tip comes from your own days; it may not fit every day.",
        Evidence.STRONG)

    val HEART_APPS = Science("heartapps", "Heart rate during apps", "cardiovascular reactivity",
        "Some apps get your heart going even when you are sitting still.",
        "How much your heart rate rose during each app, against other apps at the same time of day. Sessions where you were moving are left out.",
        "Small studies saw heart rate rise during competitive gaming, more for shooters than strategy games.",
        "Watches measure heart rate every few minutes, so short sessions are rough.",
        Evidence.EARLY)

    val EARLY_WARNING = Science("earlywarning", "Heart rate as an early warning", "resting heart rate rise, Mishra 2020",
        "When your resting heart rate stays higher than your normal for a few days, your body may be fighting something or very tired.",
        "Your resting heart rate each day against your 14-day normal.",
        "Smartwatch data flagged 63% of COVID cases before symptoms in one study (Mishra 2020, Nature Biomedical Engineering).",
        "Many things raise heart rate: poor sleep, stress, alcohol, illness. We can't tell which.",
        Evidence.MEDIUM)

    val SLEEP_RANGE = Science("sleeprange", "Sleep over the years", "sleep length and long-term health, Cappuccio 2010",
        "Regularly sleeping too little is linked to worse health over the years.",
        "Your average sleep, kept the same for 5 years.",
        "16 studies, 1.38 million people: short sleepers had 6–18% higher risk of early death than 7–8 h sleepers (Cappuccio 2010).",
        "A study range for groups of people, not a forecast for you.",
        Evidence.STRONG)

    val STEPS_RANGE = Science("stepsrange", "Steps over the years", "daily steps and long-term health, Paluch 2022",
        "More daily steps are linked to living longer, with the benefit levelling off around 8,000–10,000 for adults under 60.",
        "Your average daily steps, kept the same for 5 years.",
        "15 groups, 47,471 adults: the most active quarter had 40–53% lower risk of early death than the least active (Paluch 2022).",
        "A study range for groups of people, not a forecast for you.",
        Evidence.STRONG)

    val RESTING_HR = Science("restinghr", "Resting heart rate", "resting heart rate and health, Zhang 2016",
        "A lower resting heart rate usually means a fitter heart.",
        "Your lowest steady heart rate while still, each day.",
        "46 studies, 1.2 million people: every 10 bpm higher was linked to about 9% higher risk of early death (Zhang 2016, CMAJ).",
        "A cheap watch can be off by a few beats.",
        Evidence.STRONG)

    val NEXT_DAY = Science("nextday", "What a short night costs tomorrow", "sleep loss and attention, Mark 2016",
        "After a short night your attention jumps around more, so you check your phone more. Many people also move more, not less.",
        "Your unlocks and steps the day after nights under 6 h, against the day after your other nights.",
        "Students who slept less had shorter focus spans and used Facebook more the next day (Mark et al. 2016, CHI, 76 students). Across 19,963 wearable users, shorter-than-usual nights were followed by more activity the next day (Leota et al. 2025, PNAS).",
        "Short nights and busy days can share a cause, like exams. These are patterns, not proof.",
        Evidence.MEDIUM)

    val CALM_HOURS = Science("calmhours", "Your calmest hours", "personal focus window, Smarr and Schirmer 2018",
        "Everyone has hours when focus comes easier, and for many students it isn't the morning.",
        "Your phone unlocks in each hour of the day, averaged over your recent days.",
        "In 14,894 students, 60% were out of sync with their class times, and they got lower grades (Smarr and Schirmer 2018, Scientific Reports). Office workers' focus peaked mid-afternoon (Mark et al. 2014, CHI).",
        "Fewer unlocks doesn't always mean focus: you might be in class or asleep.",
        Evidence.MEDIUM)

    val LATE_APPS = Science("lateapps", "Which apps cost you sleep", "app type and bedtime, Siebers 2024",
        "Not all screen time before bed hurts sleep. It depends on the app, and on using it after your bedtime.",
        "Every late-night phone run (10:30 pm to 3 am, short gaps joined), grouped by the app that started it.",
        "In 155 teens with 745,706 logged app sessions, phone use before bed didn't hurt sleep, but use after bedtime did, especially social media and games; videos didn't (Siebers et al. 2024, Communication Research).",
        "We see when the phone was used, not why. A long night can also start with a message you had to answer.",
        Evidence.MEDIUM)

    val all = listOf(NEXT_DAY, CALM_HOURS, LATE_APPS, TWIN, REGULARITY, LATE_PHONE, IF_THEN, HEART_APPS, EARLY_WARNING, SLEEP_RANGE, STEPS_RANGE, RESTING_HR)
}

/* ---- What-if maths: plain arithmetic plus published study bands. Never a forecast for the person. ---- */

/** Days of sleep missed against 7 hours a night, if this average lasted `years`. */
fun sleepMissedDays(avgSleepHours: Double, years: Int = 5): Int =
    (max(0.0, 7.0 - avgSleepHours) * 365 * years / 24).toInt()

/** Where an average sleep falls in Cappuccio 2010, in plain words. */
fun sleepBand(avgSleepHours: Double): String = when {
    avgSleepHours < 6.0 -> "Short sleep. Studies found 6–18% higher risk than 7–8 h sleepers."
    avgSleepHours < 7.0 -> "A little under the 7–8 h most studies call healthy."
    avgSleepHours <= 9.0 -> "In the 7–8 h range studies call healthy."
    else -> "Long sleep. Studies link it to higher risk too, often from illness."
}

/** Which quarter of Paluch 2022 an average step count is closest to (adults under 60). */
fun stepsBand(avgSteps: Double): String = when {
    avgSteps < 5800 -> "Least active group in the study."
    avgSteps < 7800 -> "Second group. The most active group had 40–53% lower risk than the least."
    avgSteps < 10000 -> "Third group. Benefits level off around 8,000–10,000."
    else -> "Most active group in the study."
}

/** The what-if day: today's signals with sleep and steps swapped for the slider values. */
fun whatIf(day: DaySignals, sleepHours: Double?, steps: Double?): DaySignals =
    day.copy(values = day.values.toMutableMap().apply {
        if (sleepHours != null) put(Signal.SLEEP, sleepHours)
        if (steps != null) put(Signal.STEPS, steps)
    })

/** How much bedtime moves around: the standard deviation of the last 14 bedtimes, in minutes. Null below 5 nights. */
fun bedtimeSpread(days: List<DaySignals>): Double? {
    val times = days.takeLast(14).mapNotNull { it.values[Signal.BEDTIME] }
    if (times.size < 5) return null
    val mean = times.average()
    return kotlin.math.sqrt(times.sumOf { (it - mean) * (it - mean) } / times.size)
}

/** "1 h 40 min" style, for spreads and gaps. */
fun spanText(minutes: Double): String {
    val m = minutes.toInt()
    return if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60} min"
}

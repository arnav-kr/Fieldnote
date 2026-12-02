package dev.fieldnote

import android.content.SharedPreferences

/** Saves the active goal. A goal written in the person's own words is also kept as their custom goal for Discover. */
internal fun SharedPreferences.saveGoal(text: String) {
    val goal = text.trim()
    edit().putString("goal", goal).apply { if (isCustomGoal(goal)) putString("customGoal", goal) }.apply()
}

/** The person's own goal: the saved custom goal, or the active goal if it isn't a preset. */
internal fun SharedPreferences.customGoal(): String =
    getString("customGoal", null)?.takeIf { it.isNotBlank() } ?: getString("goal", "").orEmpty().takeIf(::isCustomGoal).orEmpty()

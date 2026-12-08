package com.swoll.app.domain

data class WarmupDrill(val name: String, val seconds: Int, val cue: String)

/** A 5-minute dynamic warm-up: one general minute, then drills matched to the day's movement patterns. */
object WarmupRoutineBuilder {
    const val TOTAL_SECONDS = 300

    private val GENERAL = WarmupDrill("Marching or easy jumping jacks", 60, "Get your heart rate up gently; swing your arms.")

    private val BY_PATTERN: Map<MovementPattern, List<WarmupDrill>> = mapOf(
        MovementPattern.SQUAT to listOf(
            WarmupDrill("Bodyweight squats", 45, "Slow and deep, heels down, chest up."),
            WarmupDrill("Deep squat hold with elbow pushes", 30, "Sit in the bottom and gently press knees out with your elbows."),
        ),
        MovementPattern.HINGE to listOf(
            WarmupDrill("Hip hinge drill", 45, "Hands on hips, push hips back with soft knees, stand tall."),
            WarmupDrill("Glute bridges", 45, "Squeeze at the top for a second each rep."),
        ),
        MovementPattern.SINGLE_LEG to listOf(
            WarmupDrill("Reverse lunges", 45, "Alternate legs, step back softly."),
        ),
        MovementPattern.HORIZONTAL_PUSH to listOf(
            WarmupDrill("Arm circles", 30, "Small to big circles, both directions."),
            WarmupDrill("Scapular push-ups", 45, "In a push-up position, let your chest sink between your shoulders, then push it away."),
        ),
        MovementPattern.VERTICAL_PUSH to listOf(
            WarmupDrill("Wall slides", 45, "Back and arms against a wall, slide arms up and down slowly."),
        ),
        MovementPattern.HORIZONTAL_PULL to listOf(
            WarmupDrill("Band pull-aparts or arm swings", 45, "Open the chest and squeeze the shoulder blades."),
        ),
        MovementPattern.VERTICAL_PULL to listOf(
            WarmupDrill("Lat stretch with reach", 45, "Hold a doorframe, sit hips back and reach long through each side."),
        ),
        MovementPattern.CORE to listOf(
            WarmupDrill("Cat-cow", 30, "On hands and knees, round then arch your back slowly."),
        ),
        MovementPattern.CARRY to listOf(
            WarmupDrill("Bear crawl hold", 30, "Knees an inch off the floor, back flat, breathe."),
        ),
    )

    fun build(patterns: List<MovementPattern>): List<WarmupDrill> {
        val drills = mutableListOf(GENERAL)
        var used = GENERAL.seconds
        val queue = patterns.distinct().filter { it in BY_PATTERN }.map { BY_PATTERN.getValue(it).toMutableList() }
        // Round-robin so every pattern gets a drill before any gets two.
        var added = true
        while (added && used < TOTAL_SECONDS) {
            added = false
            for (list in queue) {
                val drill = list.removeFirstOrNull() ?: continue
                if (used + drill.seconds > TOTAL_SECONDS) continue
                drills += drill; used += drill.seconds; added = true
            }
        }
        if (used < TOTAL_SECONDS) drills += WarmupDrill("Light ramp-up of your first exercise", TOTAL_SECONDS - used, "Do an easy set or two of the first lift with light weight.")
        return drills
    }
}

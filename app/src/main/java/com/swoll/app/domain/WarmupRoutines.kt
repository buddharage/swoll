package com.swoll.app.domain

import kotlinx.serialization.Serializable

@Serializable
data class WarmupDrill(val name: String, val seconds: Int, val cue: String)

/** Built-in 5-minute warm-ups per location. Coach can save its own per location on the profile; null keeps these. */
object WarmupRoutines {
    val GYM = listOf(
        WarmupDrill("Easy cycling", 120, "Stationary bike, light resistance. Easy enough to chat."),
        WarmupDrill("Steady cycling", 120, "Add a little resistance. Breathing harder, still in control."),
        WarmupDrill("Cycling pick-ups", 60, "Alternate 15 seconds a bit faster with 15 seconds easy."),
    )

    /** No equipment, so it also covers a bodyweight session away from home. */
    val HOME = listOf(
        WarmupDrill("Marching or easy jumping jacks", 60, "Get your heart rate up gently; swing your arms."),
        WarmupDrill("Arm circles", 30, "Small to big circles, both directions."),
        WarmupDrill("Bodyweight squats", 45, "Slow and deep, heels down, chest up."),
        WarmupDrill("Hip hinges", 45, "Hands on hips, push hips back with soft knees, stand tall."),
        WarmupDrill("Reverse lunges", 45, "Alternate legs, step back softly."),
        WarmupDrill("Inchworms", 45, "Walk your hands out to a push-up position and back; bend your knees as much as you need."),
        WarmupDrill("Glute bridges", 30, "Squeeze at the top for a second each rep."),
    )

    fun forLocation(location: Location, savedGym: List<WarmupDrill>?, savedHome: List<WarmupDrill>?): List<WarmupDrill> =
        if (location == Location.GYM) savedGym ?: GYM else savedHome ?: HOME

    fun validate(drills: List<WarmupDrill>) {
        require(drills.size in 1..12) { "A warm-up needs 1 to 12 drills" }
        drills.forEach { d ->
            require(d.name.isNotBlank() && d.name.length <= 80) { "Each drill needs a name of at most 80 characters" }
            require(d.seconds in 10..600) { "${d.name}: seconds must be 10 to 600" }
            require(d.cue.length <= 200) { "${d.name}: keep the cue under 200 characters" }
        }
        require(drills.sumOf { it.seconds } in 60..1200) { "A warm-up should total 1 to 20 minutes" }
    }
}

package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

/** One actionable tip for next session, picked by priority from simple rules. */
object TipBuilder {

    fun tip(
        sessionSets: List<SetLogEntity>,
        exercises: Map<String, ExerciseEntity>,
        targets: Map<String, IntRange>,
        weeklyVolume: List<MuscleVolume>,
        units: Units,
    ): String {
        val working = sessionSets.filter { !it.isWarmup }
        val grinder = working.filter { (it.rpe ?: 0) >= 9 }.maxByOrNull { it.rpe ?: 0 }
        if (grinder != null) {
            val name = exercises[grinder.exerciseId]?.name ?: "one lift"
            return "$name felt like a ${grinder.rpe}/10. Next time keep the same weight and stop with 1 to 2 reps in the tank; form first."
        }
        val missed = working.firstOrNull { s -> targets[s.exerciseId]?.let { s.reps < it.first } == true }
        if (missed != null) {
            val name = exercises[missed.exerciseId]?.name ?: "one lift"
            return "You came in under the rep range on $name. Keep the weight the same next time and aim to add a rep per set."
        }
        val earned = working.groupBy { it.exerciseId }.entries.firstOrNull { (id, sets) ->
            val range = targets[id] ?: return@firstOrNull false
            sets.isNotEmpty() && sets.all { it.reps >= range.last } && exercises[id]?.let { Loading.isLoaded(it.loadType) } == true
        }
        if (earned != null) {
            val ex = exercises.getValue(earned.key)
            val step = Loading.increment(ex.loadType, units)
            return "You hit the top of the range on every ${ex.name} set. Add ${step.toInt()} ${if (units == Units.LB) "lb" else "kg"} next time."
        }
        val gap = weeklyVolume.firstOrNull { it.muscle in VolumeAnalyzer.KEY_MUSCLES && it.status == MuscleVolume.Status.UNDER }
        if (gap != null) {
            val sets = "%.0f".format(gap.sets)
            return "${gap.muscle.label} has only $sets set${if (sets == "1") "" else "s"} this week. Your next session covers it; try not to skip it."
        }
        return "Solid session. Log your sets the same way next time so the app can keep progressing your weights."
    }
}

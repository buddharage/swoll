package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

data class Recommendation(
    val weightKg: Double,
    val targetReps: Int,
    val increased: Boolean,
    val reason: String,
)

/**
 * Double progression: keep the weight until every working set reaches the top of the rep range,
 * then add the smallest loadable step and start again at the bottom of the range.
 */
object ProgressionEngine {

    fun recommend(
        exercise: ExerciseEntity,
        repLow: Int,
        repHigh: Int,
        plannedSets: Int,
        lastSession: List<SetLogEntity>,
        units: Units,
    ): Recommendation {
        val working = lastSession.filter { !it.isWarmup }
        val loaded = Loading.isLoaded(exercise.loadType)

        if (working.isEmpty()) {
            val start = if (loaded) Loading.roundKg(exercise.startWeightKg, exercise.loadType, units) else 0.0
            return Recommendation(start, repLow, false, "First time: start light and own the form.")
        }

        val lastWeight = working.maxOf { it.weightKg }
        val allAtTop = working.size >= plannedSets && working.all { it.reps >= repHigh }

        if (!allAtTop) {
            val next = (working.minOf { it.reps } + 1).coerceIn(repLow, repHigh)
            return Recommendation(lastWeight, next, false, "Same weight; aim for $next reps on every set.")
        }

        if (!loaded || (exercise.loadType == LoadType.TIMED && lastWeight == 0.0)) {
            return Recommendation(
                lastWeight, repHigh, false,
                "You hit the top of the range on every set. Ask Coach for a harder variation or add a set.",
            )
        }

        val step = unitToKg(Loading.increment(exercise.loadType, units), units)
        val next = Loading.roundKg(lastWeight + step, exercise.loadType, units)
        return Recommendation(
            next, repLow, true,
            "Every set hit $repHigh reps. Add ${Loading.display(step, units)} and start back at $repLow.",
        )
    }
}

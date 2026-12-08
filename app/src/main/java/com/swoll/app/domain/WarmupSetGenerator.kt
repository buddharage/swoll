package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity

data class WarmupSet(val weightKg: Double, val reps: Int)

/** 2 to 3 lighter ramp-up sets before loaded compound lifts. */
object WarmupSetGenerator {

    fun generate(exercise: ExerciseEntity, workingWeightKg: Double, units: Units): List<WarmupSet> {
        if (!exercise.isCompound || !Loading.isLoaded(exercise.loadType) || exercise.loadType == LoadType.TIMED) return emptyList()
        val ramp = when (exercise.loadType) {
            LoadType.BARBELL -> listOf(0.4 to 8, 0.6 to 5, 0.8 to 3)
            else -> listOf(0.5 to 8, 0.75 to 4)
        }
        val step = unitToKg(Loading.increment(exercise.loadType, units), units)
        val sets = mutableListOf<WarmupSet>()
        if (exercise.loadType == LoadType.BARBELL) {
            val bar = unitToKg(Loading.barWeight(units), units)
            if (workingWeightKg - bar >= step * 2) sets += WarmupSet(bar, 10)
        }
        for ((pct, reps) in ramp) {
            val w = Loading.roundKg(workingWeightKg * pct, exercise.loadType, units, down = true)
            if (w <= 0.0 || workingWeightKg - w < step - 1e-6) continue
            if (sets.any { kotlin.math.abs(it.weightKg - w) < 1e-6 }) continue
            sets += WarmupSet(w, reps)
        }
        return sets.takeLast(3)
    }
}

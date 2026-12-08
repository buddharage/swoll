package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

data class MuscleVolume(val muscle: Muscle, val sets: Double, val status: Status) {
    enum class Status { UNDER, OK, OVER }
}

/** Weekly hard sets per muscle: a working set counts 1 for each primary muscle and 0.5 for each secondary. */
object VolumeAnalyzer {
    const val UNDER = 6.0
    const val OVER = 20.0

    fun weekly(sets: List<SetLogEntity>, exercises: Map<String, ExerciseEntity>): List<MuscleVolume> {
        val totals = Muscle.entries.associateWith { 0.0 }.toMutableMap()
        for (s in sets) {
            if (s.isWarmup || s.deletedAt != null) continue
            val ex = exercises[s.exerciseId] ?: continue
            ex.primaryMuscles.forEach { totals[it] = totals.getValue(it) + 1.0 }
            ex.secondaryMuscles.forEach { totals[it] = totals.getValue(it) + 0.5 }
        }
        return totals.map { (m, v) ->
            MuscleVolume(m, v, when {
                v < UNDER -> MuscleVolume.Status.UNDER
                v > OVER -> MuscleVolume.Status.OVER
                else -> MuscleVolume.Status.OK
            })
        }.sortedByDescending { it.sets }
    }

    /** Muscle groups a beginner full-body plan should hit; small muscles under target aren't flagged. */
    val KEY_MUSCLES = setOf(Muscle.CHEST, Muscle.LATS, Muscle.UPPER_BACK, Muscle.QUADS, Muscle.GLUTES, Muscle.HAMSTRINGS, Muscle.FRONT_DELTS)
}

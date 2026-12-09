package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

data class MuscleFreshness(val muscle: Muscle, val percent: Int)

/**
 * Estimated recovery per muscle, from working sets in the last [WINDOW_HOURS].
 *
 * - The 48 h window is Swoll's choice, not a published rest rule. It's anchored to the 36-48 h that muscle protein
 *   synthesis stays raised after a session, and to beginners training two to three alternating days a week (ACSM 2009
 *   position stand, "Progression models in resistance training for healthy adults").
 * - Sets weigh as in [VolumeAnalyzer]: 1 for each primary muscle, 0.5 for each secondary.
 * - The linear fade and [PER_SET] are Swoll's own estimates too: ten fresh hard sets for a muscle leave it at 0%.
 */
object MuscleRecovery {
    const val WINDOW_HOURS = 48.0
    const val PER_SET = 10.0
    private const val HOUR_MS = 3_600_000.0

    /** Every muscle, least recovered first. */
    fun estimate(sets: List<SetLogEntity>, exercises: Map<String, ExerciseEntity>, nowMillis: Long): List<MuscleFreshness> {
        val cost = Muscle.entries.associateWith { 0.0 }.toMutableMap()
        for (s in sets) {
            if (s.isWarmup || s.deletedAt != null) continue
            val ex = exercises[s.exerciseId] ?: continue
            val hours = (nowMillis - s.completedAt) / HOUR_MS
            if (hours < 0 || hours >= WINDOW_HOURS) continue
            val fade = 1 - hours / WINDOW_HOURS
            ex.primaryMuscles.forEach { cost[it] = cost.getValue(it) + PER_SET * fade }
            ex.secondaryMuscles.forEach { cost[it] = cost.getValue(it) + PER_SET * 0.5 * fade }
        }
        return cost.map { (m, c) -> MuscleFreshness(m, (100 - c).coerceIn(0.0, 100.0).toInt()) }.sortedBy { it.percent }
    }
}

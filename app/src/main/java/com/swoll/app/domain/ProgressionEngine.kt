package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

data class Recommendation(
    val weightKg: Double,
    val targetReps: Int,
    val increased: Boolean,
    val reason: String,
    /** True when the weight was cut back after a stall. */
    val deload: Boolean = false,
)

/**
 * Double progression: keep the weight until every working set reaches the top of the rep range,
 * then add the smallest loadable step and start again at the bottom of the range.
 *
 * A loaded lift stuck at the same weight for [STALL_SESSIONS] sessions without adding a rep drops
 * about 10% so the lifter can build back up with good form.
 */
object ProgressionEngine {
    const val STALL_SESSIONS = 3
    private const val DELOAD = 0.9

    fun recommend(
        exercise: ExerciseEntity,
        repLow: Int,
        repHigh: Int,
        plannedSets: Int,
        lastSession: List<SetLogEntity>,
        units: Units,
        /** Earlier working sets for this exercise across sessions; used only to spot a stall. */
        history: List<SetLogEntity> = emptyList(),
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
            if (loaded && stalled(history, lastWeight, plannedSets)) {
                val down = Loading.roundKg(lastWeight * DELOAD, exercise.loadType, units, down = true)
                if (down > 0 && down < lastWeight - 1e-6) {
                    return Recommendation(
                        down, repLow, false,
                        "Stuck at ${Loading.display(lastWeight, units)} for $STALL_SESSIONS sessions. Drop to ${Loading.display(down, units)} and build back up.",
                        deload = true,
                    )
                }
            }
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

    /**
     * The last [STALL_SESSIONS] full sessions all used [weightKg] and total reps never went up.
     * Sessions with fewer than [plannedSets] working sets (ended early, skipped, cut by readiness) are left out.
     */
    internal fun stalled(history: List<SetLogEntity>, weightKg: Double, plannedSets: Int): Boolean {
        val sessions = history.filter { !it.isWarmup }.groupBy { it.sessionId }.values
            .filter { it.size >= plannedSets }
            .sortedBy { sets -> sets.minOf { it.completedAt } }
            .takeLast(STALL_SESSIONS)
        if (sessions.size < STALL_SESSIONS) return false
        if (sessions.any { sets -> kotlin.math.abs(sets.maxOf { it.weightKg } - weightKg) > 1e-6 }) return false
        val reps = sessions.map { sets -> sets.sumOf { it.reps } }
        return reps.zipWithNext().none { (a, b) -> b > a }
    }
}

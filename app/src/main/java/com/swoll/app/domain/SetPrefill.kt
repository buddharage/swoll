package com.swoll.app.domain

import com.swoll.app.data.db.SetLogEntity

data class Prefill(val weightKg: Double, val reps: Int, val isWarmup: Boolean)

/** What the set logger shows for the next set, from this session and the previous one. */
object SetPrefill {

    fun next(
        targetWeightKg: Double?,
        repLow: Int,
        repHigh: Int,
        doneThisSession: List<SetLogEntity>,
        lastSession: List<SetLogEntity>,
        warmups: List<WarmupSet>,
        /** Per-set rep targets from [ProgressionEngine]; when given, set k is prefilled with its own target. */
        setReps: List<Int> = emptyList(),
    ): Prefill {
        val warmupsDone = doneThisSession.count { it.isWarmup }
        val workingDone = doneThisSession.filter { !it.isWarmup }
        if (workingDone.isEmpty() && warmupsDone < warmups.size) {
            val w = warmups[warmupsDone]
            return Prefill(w.weightKg, w.reps, isWarmup = true)
        }
        workingDone.lastOrNull()?.let { return Prefill(it.weightKg, setReps.getOrNull(workingDone.size) ?: it.reps, isWarmup = false) }
        setReps.firstOrNull()?.let { first ->
            val weight = targetWeightKg ?: lastSession.filter { !it.isWarmup }.maxOfOrNull { it.weightKg } ?: 0.0
            return Prefill(weight, first, isWarmup = false)
        }

        val lastWorking = lastSession.filter { !it.isWarmup }
        val weight = targetWeightKg ?: lastWorking.maxOfOrNull { it.weightKg } ?: 0.0
        val lastWeight = lastWorking.maxOfOrNull { it.weightKg }
        val reps = when {
            lastWeight == null -> repLow
            weight > lastWeight + 1e-6 -> repLow
            else -> lastWorking.firstOrNull()?.reps?.coerceIn(repLow, repHigh) ?: repLow
        }
        return Prefill(weight, reps, isWarmup = false)
    }

    /** The rest timer starts after working sets only; warm-ups flow straight into the next set, and the last set has nothing to rest for. */
    fun startsRestTimer(isWarmup: Boolean, workoutDone: Boolean = false): Boolean = !isWarmup && !workoutDone
}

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
    /** Target reps for each working set, in order; [targetReps] is the lowest of them. */
    val setReps: List<Int> = emptyList(),
)

/**
 * Rep-ladder progression. Each set has its own rep target, taken from what was done last time. Every session one set
 * climbs a rep, first set first; once every set reaches the top of the range, the weight goes up one loadable step.
 *
 * - The new weight's starting reps come from an estimated one-rep max (Epley: weight x (1 + reps / 30)), leaving two
 *   reps in reserve, and never below the bottom of the range.
 * - A set rated Hard (RPE 9 or more) holds the ladder where it is; a session where every rated set was Easy (RPE 6 or
 *   less) climbs two rungs.
 * - A loaded lift stuck at the same weight for [STALL_SESSIONS] sessions without adding a rep drops about 10% so the
 *   lifter can build back up with good form.
 */
object ProgressionEngine {
    const val STALL_SESSIONS = 3
    private const val DELOAD = 0.9
    const val EASY_RPE = 6
    const val HARD_RPE = 9
    private const val RESERVE_REPS = 2

    /** Epley estimate of a one-rep max; a single is its own max. */
    fun estimatedOneRepMax(weightKg: Double, reps: Int): Double = when {
        reps <= 0 -> 0.0
        reps == 1 -> weightKg
        else -> weightKg * (1 + reps / 30.0)
    }

    /** Best estimated one-rep max among working sets. */
    fun estimatedOneRepMax(sets: List<SetLogEntity>): Double? =
        sets.filter { !it.isWarmup && it.weightKg > 0 }.maxOfOrNull { estimatedOneRepMax(it.weightKg, it.reps) }

    fun recommend(
        exercise: ExerciseEntity,
        repLow: Int,
        repHigh: Int,
        plannedSets: Int,
        lastSession: List<SetLogEntity>,
        units: Units,
        /** Earlier working sets for this exercise across sessions; used only to spot a stall. */
        history: List<SetLogEntity> = emptyList(),
        /** First-session weight personalised by [StartingLoad]; without it the library default is used. */
        start: StartingLoad.Result? = null,
    ): Recommendation {
        val working = lastSession.filter { !it.isWarmup }
        val loaded = Loading.isLoaded(exercise.loadType)

        val bottom = List(plannedSets) { repLow }
        if (working.isEmpty()) {
            val weight = if (!loaded) 0.0 else start?.weightKg ?: Loading.roundKg(exercise.startWeightKg, exercise.loadType, units)
            val basis = start?.takeIf { loaded }?.let { " Starting weight: ${it.basis}." } ?: ""
            return Recommendation(weight, repLow, false, "First time: start light and own the form.$basis", setReps = bottom)
        }

        val lastWeight = working.maxOf { it.weightKg }
        val allAtTop = working.size >= plannedSets && working.all { it.reps >= repHigh }
        val atWeight = working.filter { kotlin.math.abs(it.weightKg - lastWeight) < 1e-6 }.sortedBy { it.setIndex }
        val rated = working.mapNotNull { it.rpe }
        val hard = rated.any { it >= HARD_RPE }
        val easy = rated.isNotEmpty() && rated.all { it <= EASY_RPE }

        if (!allAtTop) {
            if (loaded && stalled(history, lastWeight, plannedSets)) {
                val down = Loading.roundKg(lastWeight * DELOAD, exercise.loadType, units, down = true)
                if (down > 0 && down < lastWeight - 1e-6) {
                    return Recommendation(
                        down, repLow, false,
                        "Stuck at ${Loading.display(lastWeight, units)} for $STALL_SESSIONS sessions. Drop to ${Loading.display(down, units)} and build back up.",
                        deload = true, setReps = bottom,
                    )
                }
            }
            val ladder = climb(ladderFrom(atWeight, plannedSets, repLow, repHigh), repHigh, if (hard) 0 else if (easy) 2 else 1)
            val why = when {
                hard -> "Same weight and reps: last time felt hard."
                easy -> "Same weight; last time felt easy, so two sets go up a rep."
                else -> "Same weight; one set goes up a rep."
            }
            return Recommendation(lastWeight, ladder.minOrNull() ?: repLow, false, "$why Aim for ${ladder.joinToString(", ")}.", setReps = ladder)
        }

        if (!loaded || (exercise.loadType == LoadType.TIMED && lastWeight == 0.0)) {
            return Recommendation(
                lastWeight, repHigh, false,
                "You hit the top of the range on every set. Ask Coach for a harder variation or add a set.",
                setReps = List(plannedSets) { repHigh },
            )
        }

        if (hard) {
            return Recommendation(
                lastWeight, repHigh, false, "Every set hit $repHigh reps but it felt hard: repeat it before adding weight.",
                setReps = List(plannedSets) { repHigh },
            )
        }

        val step = unitToKg(Loading.increment(exercise.loadType, units), units)
        val next = Loading.roundKg(lastWeight + step, exercise.loadType, units)
        val start = startingReps(estimatedOneRepMax(working) ?: 0.0, next, repLow, repHigh)
        return Recommendation(
            next, start, true,
            "Every set hit $repHigh reps. Add ${Loading.display(step, units)} and start at $start.",
            setReps = List(plannedSets) { start },
        )
    }

    /** Reps to aim for at a new weight: what the one-rep max predicts, less [RESERVE_REPS], kept inside the range. */
    internal fun startingReps(oneRepMaxKg: Double, weightKg: Double, repLow: Int, repHigh: Int): Int {
        if (weightKg <= 0 || oneRepMaxKg <= weightKg) return repLow
        val predicted = (30 * (oneRepMaxKg / weightKg - 1)).toInt() - RESERVE_REPS
        return predicted.coerceIn(repLow, repHigh)
    }

    /** Last session's reps at its top weight, set by set, inside the range. Sets it didn't get to repeat its lowest. */
    internal fun ladderFrom(atWeight: List<SetLogEntity>, plannedSets: Int, repLow: Int, repHigh: Int): List<Int> {
        val done = atWeight.map { it.reps.coerceIn(repLow, repHigh) }
        val fill = done.minOrNull() ?: repLow
        return List(plannedSets) { i -> done.getOrElse(i) { fill } }
    }

    /** Adds one rep to each of the first [steps] sets still below the top. */
    internal fun climb(ladder: List<Int>, repHigh: Int, steps: Int): List<Int> {
        val rising = ladder.indices.filter { ladder[it] < repHigh }.take(steps).toSet()
        return ladder.mapIndexed { i, r -> if (i in rising) r + 1 else r }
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

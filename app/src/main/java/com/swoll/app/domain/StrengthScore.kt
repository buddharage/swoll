package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

/**
 * One-rep max over body weight at which a lifter reaches each level, Beginner to Elite, for men and women.
 *
 * From Strength Level's "Bodyweight Ratio" tables (community data, read December 2026), one page per lift:
 * https://strengthlevel.com/strength-standards/<slug>. Dumbbell standards are for one dumbbell, as the app logs them.
 * Strength Level also publishes tables by age, but not as ratios, so the score isn't age-adjusted.
 */
enum class LiftStandard(val slug: String, val male: List<Double>, val female: List<Double>) {
    BENCH_PRESS("bench-press", listOf(0.50, 1.00, 1.25, 1.50, 2.00), listOf(0.30, 0.50, 0.75, 1.10, 1.45)),
    SQUAT("squat", listOf(0.75, 1.25, 1.75, 2.25, 2.75), listOf(0.50, 0.75, 1.25, 1.75, 2.25)),
    DEADLIFT("deadlift", listOf(1.00, 1.50, 2.00, 2.50, 3.25), listOf(0.75, 1.00, 1.50, 2.00, 2.50)),
    SHOULDER_PRESS("shoulder-press", listOf(0.35, 0.55, 0.80, 1.05, 1.35), listOf(0.20, 0.35, 0.50, 0.70, 0.95)),
    BENT_OVER_ROW("bent-over-row", listOf(0.50, 0.75, 1.00, 1.50, 1.75), listOf(0.30, 0.45, 0.70, 0.95, 1.25)),
    LAT_PULLDOWN("lat-pulldown", listOf(0.50, 0.75, 1.00, 1.50, 1.75), listOf(0.35, 0.50, 0.75, 0.95, 1.25)),
    DUMBBELL_BENCH_PRESS("dumbbell-bench-press", listOf(0.20, 0.35, 0.50, 0.70, 0.90), listOf(0.10, 0.20, 0.30, 0.45, 0.60)),
    GOBLET_SQUAT("goblet-squat", listOf(0.20, 0.35, 0.55, 0.75, 1.05), listOf(0.15, 0.25, 0.40, 0.60, 0.80)),
    DUMBBELL_SHOULDER_PRESS("dumbbell-shoulder-press", listOf(0.15, 0.25, 0.40, 0.55, 0.70), listOf(0.10, 0.15, 0.25, 0.35, 0.45)),
    DUMBBELL_ROW("dumbbell-row", listOf(0.20, 0.35, 0.55, 0.75, 1.00), listOf(0.15, 0.25, 0.35, 0.45, 0.60)),
    DUMBBELL_ROMANIAN_DEADLIFT("dumbbell-romanian-deadlift", listOf(0.20, 0.35, 0.55, 0.80, 1.05), listOf(0.15, 0.30, 0.45, 0.65, 0.85)),
    SEATED_CABLE_ROW("seated-cable-row", listOf(0.50, 0.75, 1.00, 1.50, 1.75), listOf(0.35, 0.50, 0.75, 1.00, 1.30)),
    MACHINE_ROW("machine-row", listOf(0.50, 0.75, 1.25, 1.75, 2.50), listOf(0.25, 0.50, 0.75, 1.25, 1.50)),
    MACHINE_SHOULDER_PRESS("machine-shoulder-press", listOf(0.25, 0.50, 1.00, 1.50, 2.00), listOf(0.10, 0.25, 0.50, 0.75, 1.05)),
    HIP_THRUST("hip-thrust", listOf(0.50, 1.25, 1.75, 2.75, 3.75), listOf(0.50, 1.00, 1.75, 2.50, 3.25)),
    ROMANIAN_DEADLIFT("romanian-deadlift", listOf(0.75, 1.00, 1.50, 2.00, 2.75), listOf(0.50, 0.75, 1.00, 1.50, 2.00)),

    /** Strength Level's leg press page is the sled (45-degree) leg press, the usual gym machine. */
    LEG_PRESS("sled-leg-press", listOf(1.25, 2.00, 2.75, 4.00, 5.25), listOf(0.75, 1.50, 2.25, 3.25, 4.50)),
    ;

    fun tiers(sex: Sex): List<Double> = if (sex == Sex.MALE) male else female

    companion object {
        /** Library exercises scored against their own lift's standard. Variations with no published standard stay unscored. */
        val byExercise: Map<String, LiftStandard> = mapOf(
            "barbell_bench_press" to BENCH_PRESS, "barbell_back_squat" to SQUAT, "barbell_deadlift" to DEADLIFT,
            "barbell_overhead_press" to SHOULDER_PRESS, "barbell_row" to BENT_OVER_ROW, "lat_pulldown" to LAT_PULLDOWN,
            "dumbbell_bench_press" to DUMBBELL_BENCH_PRESS, "goblet_squat" to GOBLET_SQUAT,
            "dumbbell_shoulder_press" to DUMBBELL_SHOULDER_PRESS, "one_arm_dumbbell_row" to DUMBBELL_ROW,
            "dumbbell_romanian_deadlift" to DUMBBELL_ROMANIAN_DEADLIFT, "seated_cable_row" to SEATED_CABLE_ROW,
            "machine_row" to MACHINE_ROW, "machine_shoulder_press" to MACHINE_SHOULDER_PRESS, "hip_thrust" to HIP_THRUST,
            "romanian_deadlift" to ROMANIAN_DEADLIFT, "leg_press" to LEG_PRESS,
        )
    }
}

enum class StrengthLevel(val label: String) { UNTRAINED("Getting started"), BEGINNER("Beginner"), NOVICE("Novice"), INTERMEDIATE("Intermediate"), ADVANCED("Advanced"), ELITE("Elite") }

data class LiftScore(val exercise: ExerciseEntity, val oneRepMaxKg: Double, val ratio: Double, val score: Int, val level: StrengthLevel)
data class MuscleScore(val muscle: Muscle, val score: Int, val level: StrengthLevel, val bestLift: String)
data class StrengthReport(val overall: Int, val level: StrengthLevel, val lifts: List<LiftScore>, val muscles: List<MuscleScore>)

/**
 * A 0 to 100 score per lift: Beginner is 20, Novice 40, Intermediate 60, Advanced 80, Elite 100, interpolated in between
 * and from 0 below Beginner. A muscle scores its best lift that trains it as a primary muscle; the overall score is the
 * average across scored muscles.
 */
object StrengthScore {
    private const val MAX_REPS_FOR_ESTIMATE = 15

    fun score(ratio: Double, tiers: List<Double>): Int {
        if (ratio <= 0) return 0
        if (ratio < tiers[0]) return (20 * ratio / tiers[0]).toInt()
        for (i in 0 until tiers.lastIndex) {
            if (ratio < tiers[i + 1]) return (20 * (i + 1) + 20 * (ratio - tiers[i]) / (tiers[i + 1] - tiers[i])).toInt()
        }
        return 100
    }

    fun level(score: Int): StrengthLevel = when {
        score >= 100 -> StrengthLevel.ELITE
        score >= 80 -> StrengthLevel.ADVANCED
        score >= 60 -> StrengthLevel.INTERMEDIATE
        score >= 40 -> StrengthLevel.NOVICE
        score >= 20 -> StrengthLevel.BEGINNER
        else -> StrengthLevel.UNTRAINED
    }

    /**
     * Scores the best estimated one-rep max per lift among [sets] (Epley, working sets of at most 15 reps).
     * Null when there's nothing to score; the caller needs [sex] and [bodyWeightKg] to be known.
     */
    fun report(sets: List<SetLogEntity>, library: Map<String, ExerciseEntity>, sex: Sex, bodyWeightKg: Double): StrengthReport? {
        val lifts = sets.asSequence()
            .filter { !it.isWarmup && it.weightKg > 0 && it.reps in 1..MAX_REPS_FOR_ESTIMATE && it.exerciseId in LiftStandard.byExercise }
            .groupBy { it.exerciseId }
            .mapNotNull { (id, s) ->
                val ex = library[id] ?: return@mapNotNull null
                val orm = s.maxOf { ProgressionEngine.estimatedOneRepMax(it.weightKg, it.reps) }
                val ratio = orm / bodyWeightKg
                val sc = score(ratio, LiftStandard.byExercise.getValue(id).tiers(sex))
                LiftScore(ex, orm, ratio, sc, level(sc))
            }
            .sortedByDescending { it.score }
        if (lifts.isEmpty()) return null
        val muscles = lifts.flatMap { l -> l.exercise.primaryMuscles.map { it to l } }
            .groupBy({ it.first }, { it.second })
            .map { (m, ls) -> ls.maxBy { it.score }.let { MuscleScore(m, it.score, it.level, it.exercise.name) } }
            .sortedByDescending { it.score }
        val overall = muscles.map { it.score }.average().toInt()
        return StrengthReport(overall, level(overall), lifts, muscles)
    }
}

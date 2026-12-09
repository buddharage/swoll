package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity

/**
 * First-session weight for an exercise with no history, from published standards and guidelines.
 *
 * - **Expected one-rep max:** the Strength Level Beginner ratio for the user's sex ([LiftStandard]) times body weight,
 *   scaled for age by [ageFactor].
 * - **Working weight:** a share of that one-rep max. ACSM's 2009 progression models stand: "For novice individuals ...
 *   moderate loading (50–60% of 1 RM or less) be used initially as learning proper form, and technique is paramount."
 *   Garber 2011 (ACSM) and the 2023 AHA statement give 40–50% and 40–60% for older or sedentary beginners, and the AHA
 *   says people with controlled hypertension should keep to low to moderate intensity.
 * - **Asthma:** guidelines (EAACI 2025, after ACSM's GETP; GINA 2025) prescribe resistance loads as for other adults,
 *   with a thorough warm-up and a reliever to hand, so asthma doesn't change the weight; see [cautions].
 *
 * Lifts with no published standard, or a user with no sex or weight saved, keep the library's hand-set weight.
 * The day's energy and soreness adjust it further at workout start (ReadinessEngine).
 */
object StartingLoad {
    private const val NOVICE_SHARE = 0.50
    private const val CAUTIOUS_SHARE = 0.40
    const val OLDER_ADULT_AGE = 65

    /**
     * Beginner one-rep max at each age relative to ages 25 to 40, from Strength Level's male bench press "By Age"
     * table (107 lb at 25–40), the finest-grained of the tables read. Its dumbbell bench, lat pulldown and goblet squat
     * tables for both sexes follow the same curve to within their whole-pound rounding.
     */
    private val AGE_CURVE = listOf(
        15 to 91.0 / 107, 20 to 104.0 / 107, 25 to 1.0, 40 to 1.0, 45 to 101.0 / 107, 50 to 95.0 / 107, 55 to 87.0 / 107,
        60 to 80.0 / 107, 65 to 72.0 / 107, 70 to 65.0 / 107, 75 to 58.0 / 107, 80 to 52.0 / 107, 85 to 47.0 / 107, 90 to 42.0 / 107,
    )

    fun ageFactor(age: Int?): Double {
        if (age == null) return 1.0
        val first = AGE_CURVE.first(); val last = AGE_CURVE.last()
        if (age <= first.first) return first.second
        if (age >= last.first) return last.second
        val (a0, f0) = AGE_CURVE.last { it.first <= age }
        val (a1, f1) = AGE_CURVE.first { it.first > age }
        return f0 + (f1 - f0) * (age - a0) / (a1 - a0).toDouble()
    }

    /** True when [healthNotes] (the profile's injuries and conditions text) mentions high blood pressure. */
    fun hypertension(healthNotes: String): Boolean =
        Regex("hypertension|high blood pressure|\\bhbp\\b", RegexOption.IGNORE_CASE).containsMatchIn(healthNotes)

    fun asthma(healthNotes: String): Boolean = Regex("asthma", RegexOption.IGNORE_CASE).containsMatchIn(healthNotes)

    data class Result(val weightKg: Double, val basis: String)

    fun forExercise(ex: ExerciseEntity, sex: Sex?, bodyWeightKg: Double?, age: Int?, healthNotes: String, units: Units): Result {
        val library = Result(Loading.roundKg(ex.startWeightKg, ex.loadType, units), "the library's default for this lift")
        if (!Loading.isLoaded(ex.loadType)) return Result(0.0, "no external load")
        val standard = LiftStandard.byExercise[ex.id] ?: return library
        if (sex == null || bodyWeightKg == null) return library
        val cautious = (age != null && age >= OLDER_ADULT_AGE) || hypertension(healthNotes)
        val share = if (cautious) CAUTIOUS_SHARE else NOVICE_SHARE
        val oneRepMax = standard.tiers(sex)[0] * bodyWeightKg * ageFactor(age)
        val kg = Loading.roundKg(oneRepMax * share, ex.loadType, units, down = true)
        val why = buildList {
            add("${(share * 100).toInt()}% of a beginner's one-rep max for your sex and body weight")
            if (age != null && ageFactor(age) < 0.999) add("adjusted for age $age")
            if (cautious) add(if (hypertension(healthNotes)) "kept low for high blood pressure" else "kept low for age 65+")
        }.joinToString(", ")
        return Result(kg, why)
    }

    /** Safety notes for the warm-up and Coach, from the profile's health text. */
    fun cautions(healthNotes: String): List<String> = buildList {
        if (asthma(healthNotes)) add("Asthma: do the full warm-up, which helps prevent exercise-induced symptoms, and keep your reliever inhaler with you.")
        if (hypertension(healthNotes)) add("High blood pressure: breathe out as you lift and don't hold your breath; take a longer cool-down.")
    }
}

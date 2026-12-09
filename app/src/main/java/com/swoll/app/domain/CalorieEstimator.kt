package com.swoll.app.domain

/**
 * MET-based estimate (Compendium of Physical Activities ranges for resistance training).
 * Total = MET x resting rate x hours; active excludes the resting 1 MET. The resting rate is
 * 1 kcal/kg/h unless age, height and weight are known, when it's Mifflin-St Jeor BMR / 24
 * (the Compendium's "corrected MET" approach).
 */
object CalorieEstimator {
    const val DEFAULT_BODY_WEIGHT_KG = 75.0

    fun met(location: Location, warmupOnly: Boolean): Double = when {
        warmupOnly -> 2.3
        location == Location.BODYWEIGHT -> 3.8
        else -> 3.5
    }

    data class Estimate(val activeKcal: Double, val totalKcal: Double)

    fun estimate(
        minutes: Double, bodyWeightKg: Double?, location: Location, warmupOnly: Boolean,
        age: Int? = null, heightCm: Double? = null, sex: Sex? = null, activity: ActivityType? = null,
    ): Estimate {
        val kg = bodyWeightKg ?: DEFAULT_BODY_WEIGHT_KG
        val hours = minutes.coerceAtLeast(0.0) / 60.0
        val m = activity?.met ?: met(location, warmupOnly)
        val restingPerHour = bmr(bodyWeightKg, heightCm, age, sex)?.let { it / 24.0 } ?: kg
        return Estimate(activeKcal = (m - 1.0) * restingPerHour * hours, totalKcal = m * restingPerHour * hours)
    }

    /** Mifflin-St Jeor kcal/day; with sex unknown, the midpoint of the male and female constants. */
    fun bmr(kg: Double?, heightCm: Double?, age: Int?, sex: Sex?): Double? {
        if (kg == null || heightCm == null || age == null) return null
        val s = when (sex) { Sex.MALE -> 5.0; Sex.FEMALE -> -161.0; null -> -78.0 }
        return 10 * kg + 6.25 * heightCm - 5 * age + s
    }
}

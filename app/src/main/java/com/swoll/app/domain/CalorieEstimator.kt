package com.swoll.app.domain

/**
 * MET-based estimate (Compendium of Physical Activities ranges for resistance training).
 * Total = MET x kg x hours; active excludes the resting 1 MET.
 */
object CalorieEstimator {
    const val DEFAULT_BODY_WEIGHT_KG = 75.0

    fun met(location: Location, warmupOnly: Boolean): Double = when {
        warmupOnly -> 2.3
        location == Location.BODYWEIGHT -> 3.8
        else -> 3.5
    }

    data class Estimate(val activeKcal: Double, val totalKcal: Double)

    fun estimate(minutes: Double, bodyWeightKg: Double?, location: Location, warmupOnly: Boolean): Estimate {
        val kg = bodyWeightKg ?: DEFAULT_BODY_WEIGHT_KG
        val hours = minutes.coerceAtLeast(0.0) / 60.0
        val m = met(location, warmupOnly)
        return Estimate(activeKcal = (m - 1.0) * kg * hours, totalKcal = m * kg * hours)
    }
}

package com.swoll.app.domain

import com.swoll.app.health.RecoverySnapshot

data class ReadinessResult(val scale: ReadinessScale, val reasons: List<String>)

/**
 * Turns last night's recovery data plus a one-tap check-in into a session adjustment.
 * Each warning sign adds points; missing metrics add nothing.
 */
object ReadinessEngine {

    fun assess(
        today: RecoverySnapshot,
        baselineRestingHr: Double?,
        baselineHrv: Double?,
        energy: Int,
        soreness: Int,
    ): ReadinessResult {
        var points = 0
        val reasons = mutableListOf<String>()
        today.sleepMinutes?.let {
            when {
                it < 6 * 60 -> { points += 2; reasons += "under 6 hours of sleep" }
                it < 7 * 60 -> { points += 1; reasons += "under 7 hours of sleep" }
            }
        }
        if (today.restingHeartRate != null && baselineRestingHr != null && today.restingHeartRate > baselineRestingHr + 5) {
            points += 1; reasons += "resting heart rate above your normal"
        }
        if (today.hrvRmssdMs != null && baselineHrv != null && today.hrvRmssdMs < baselineHrv * 0.85) {
            points += 1; reasons += "HRV below your normal"
        }
        when (energy) {
            1 -> { points += 3; reasons += "very low energy" }
            2 -> { points += 2; reasons += "low energy" }
        }
        when (soreness) {
            5 -> { points += 3; reasons += "very sore" }
            4 -> { points += 2; reasons += "quite sore" }
            3 -> points += 1
        }
        val scale = when {
            points >= 5 -> ReadinessScale.REDUCE_LOAD
            points >= 3 -> ReadinessScale.REDUCE_SETS
            else -> ReadinessScale.NORMAL
        }
        return ReadinessResult(scale, reasons)
    }

    fun adjustSets(sets: Int, scale: ReadinessScale): Int =
        if (scale == ReadinessScale.NORMAL) sets else maxOf(1, sets - 1)

    fun adjustWeightKg(kg: Double, scale: ReadinessScale, loadType: LoadType, units: Units): Double =
        if (scale == ReadinessScale.REDUCE_LOAD && Loading.isLoaded(loadType) && kg > 0) {
            Loading.roundKg(kg * 0.9, loadType, units, down = true)
        } else kg
}

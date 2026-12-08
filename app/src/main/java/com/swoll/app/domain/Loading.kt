package com.swoll.app.domain

import kotlin.math.floor
import kotlin.math.roundToInt

/** Weight steps per load type, in the user's units. */
object Loading {
    fun increment(loadType: LoadType, units: Units): Double = when (loadType) {
        LoadType.BARBELL -> if (units == Units.LB) 5.0 else 2.5
        LoadType.DUMBBELL, LoadType.TIMED -> if (units == Units.LB) 5.0 else 2.0
        LoadType.KETTLEBELL -> if (units == Units.LB) 9.0 else 4.0
        LoadType.MACHINE -> if (units == Units.LB) 10.0 else 5.0
        LoadType.CABLE -> if (units == Units.LB) 5.0 else 2.5
        LoadType.BODYWEIGHT, LoadType.BAND -> 0.0
    }

    fun barWeight(units: Units): Double = if (units == Units.LB) 45.0 else 20.0

    fun isLoaded(loadType: LoadType): Boolean = loadType != LoadType.BODYWEIGHT && loadType != LoadType.BAND

    /** Rounds a kg weight to the nearest step the user can actually load, returning kg. */
    fun roundKg(kg: Double, loadType: LoadType, units: Units, down: Boolean = false): Double {
        val step = increment(loadType, units)
        if (step == 0.0) return 0.0
        val value = kgToUnit(kg, units)
        var rounded = if (down) floor(value / step) * step else (value / step).roundToInt() * step
        if (loadType == LoadType.BARBELL) rounded = maxOf(rounded, barWeight(units))
        if (rounded < 0) rounded = 0.0
        return unitToKg(rounded, units)
    }

    fun display(kg: Double, units: Units): String {
        val v = kgToUnit(kg, units)
        val text = if (v % 1.0 < 0.05 || v % 1.0 > 0.95) v.roundToInt().toString() else "%.1f".format(v)
        return "$text ${if (units == Units.LB) "lb" else "kg"}"
    }
}

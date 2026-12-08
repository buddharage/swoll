package com.swoll.app.domain

data class PlateLoad(val perSide: List<Double>, val achievedTotal: Double, val remainder: Double)

/** Greedy plate loading per side of a standard barbell, all in the user's units. */
object PlateCalculator {
    val PLATES_LB = listOf(45.0, 35.0, 25.0, 10.0, 5.0, 2.5)
    val PLATES_KG = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    fun plates(units: Units) = if (units == Units.LB) PLATES_LB else PLATES_KG

    fun load(target: Double, units: Units, bar: Double = Loading.barWeight(units), available: List<Double> = plates(units)): PlateLoad {
        if (target <= bar) return PlateLoad(emptyList(), bar, maxOf(0.0, target - bar))
        var perSideLeft = (target - bar) / 2
        val perSide = mutableListOf<Double>()
        for (plate in available.sortedDescending()) {
            while (perSideLeft + 1e-9 >= plate) {
                perSide += plate
                perSideLeft -= plate
            }
        }
        val achieved = bar + perSide.sum() * 2
        return PlateLoad(perSide, achieved, target - achieved)
    }
}

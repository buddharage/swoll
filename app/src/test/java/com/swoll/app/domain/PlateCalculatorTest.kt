package com.swoll.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlateCalculatorTest {
    @Test fun loads135lb() {
        val load = PlateCalculator.load(135.0, Units.LB)
        assertEquals(listOf(45.0), load.perSide)
        assertEquals(0.0, load.remainder, 1e-9)
    }

    @Test fun loads100kg() {
        assertEquals(listOf(25.0, 15.0), PlateCalculator.load(100.0, Units.KG).perSide)
    }

    @Test fun reportsUnreachableRemainder() {
        val load = PlateCalculator.load(137.0, Units.LB)
        assertEquals(listOf(45.0), load.perSide)
        assertEquals(2.0, load.remainder, 1e-9)
    }

    @Test fun emptyBarNeedsNoPlates() {
        assertEquals(emptyList<Double>(), PlateCalculator.load(45.0, Units.LB).perSide)
    }
}

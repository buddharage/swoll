package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmupSetGeneratorTest {
    @Test fun threeRampSetsForHeavyCompound() {
        val squat = TestData.exercise("barbell_back_squat")
        val sets = WarmupSetGenerator.generate(squat, unitToKg(185.0, Units.LB), Units.LB)
        assertEquals(3, sets.size)
        assertTrue(sets.zipWithNext().all { (a, b) -> a.weightKg < b.weightKg })
        assertTrue(sets.all { it.weightKg < unitToKg(185.0, Units.LB) })
    }

    @Test fun noWarmupsForAccessories() {
        assertTrue(WarmupSetGenerator.generate(TestData.exercise("dumbbell_curl"), 10.0, Units.KG).isEmpty())
    }

    @Test fun noWarmupsAtEmptyBar() {
        assertTrue(WarmupSetGenerator.generate(TestData.exercise("barbell_bench_press"), 20.0, Units.KG).isEmpty())
    }
}

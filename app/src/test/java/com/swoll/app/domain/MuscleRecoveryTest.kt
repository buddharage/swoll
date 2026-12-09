package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleRecoveryTest {
    private val lib = TestData.library.associateBy { it.id }
    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L

    private fun percent(sets: List<com.swoll.app.data.db.SetLogEntity>, muscle: Muscle) =
        MuscleRecovery.estimate(sets, lib, now).first { it.muscle == muscle }.percent

    private fun curls(n: Int, hoursAgo: Long, warmup: Boolean = false) =
        List(n) { TestData.set("dumbbell_curl", 10.0, 10, index = it, warmup = warmup).copy(completedAt = now - hoursAgo * hour) }

    @Test fun noSetsMeansFullyRecovered() {
        assertTrue(MuscleRecovery.estimate(emptyList(), lib, now).all { it.percent == 100 })
    }

    @Test fun freshHardSessionIsLow() {
        assertEquals(60, percent(curls(4, 0), Muscle.BICEPS))
    }

    @Test fun costFadesOverTheWindow() {
        assertEquals(80, percent(curls(4, 24), Muscle.BICEPS))
        assertEquals(100, percent(curls(4, 48), Muscle.BICEPS))
    }

    @Test fun secondaryMuscleCountsHalf() {
        val curl = TestData.exercise("dumbbell_curl")
        val secondary = curl.secondaryMuscles.first { it !in curl.primaryMuscles }
        assertEquals(80, percent(curls(4, 0), secondary))
    }

    @Test fun warmupsDontCount() {
        assertEquals(100, percent(curls(4, 0, warmup = true), Muscle.BICEPS))
    }

    @Test fun neverBelowZero() {
        assertEquals(0, percent(curls(20, 0), Muscle.BICEPS))
    }
}

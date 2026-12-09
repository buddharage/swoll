package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthScoreTest {
    private val bench = LiftStandard.BENCH_PRESS.tiers(Sex.MALE)

    @Test fun tierBoundariesMatchTheSourceTable() {
        // Strength Level, male bench press: 0.50 / 1.00 / 1.25 / 1.50 / 2.00 x body weight.
        assertEquals(listOf(0.50, 1.00, 1.25, 1.50, 2.00), bench)
        assertEquals(listOf(0.30, 0.50, 0.75, 1.10, 1.45), LiftStandard.BENCH_PRESS.tiers(Sex.FEMALE))
        assertEquals(20, StrengthScore.score(0.50, bench))
        assertEquals(40, StrengthScore.score(1.00, bench))
        assertEquals(60, StrengthScore.score(1.25, bench))
        assertEquals(80, StrengthScore.score(1.50, bench))
        assertEquals(100, StrengthScore.score(2.00, bench))
    }

    @Test fun interpolatesBetweenAndBelowTiers() {
        assertEquals(30, StrengthScore.score(0.75, bench))
        assertEquals(10, StrengthScore.score(0.25, bench))
        assertEquals(0, StrengthScore.score(0.0, bench))
        assertEquals(100, StrengthScore.score(3.0, bench))
    }

    @Test fun levelsFollowScores() {
        assertEquals(StrengthLevel.UNTRAINED, StrengthScore.level(19))
        assertEquals(StrengthLevel.BEGINNER, StrengthScore.level(20))
        assertEquals(StrengthLevel.INTERMEDIATE, StrengthScore.level(79))
        assertEquals(StrengthLevel.ELITE, StrengthScore.level(100))
    }

    @Test fun everyMappedExerciseIsInTheLibraryAndEveryStandardIsUsed() {
        val ids = TestData.library.map { it.id }.toSet()
        assertTrue(LiftStandard.byExercise.keys.filterNot { it in ids }.toString(), LiftStandard.byExercise.keys.all { it in ids })
        assertEquals(LiftStandard.entries.toSet(), LiftStandard.byExercise.values.toSet())
        LiftStandard.entries.forEach { s -> listOf(s.male, s.female).forEach { t -> assertTrue(s.name, t.size == 5 && t.zipWithNext().all { (a, b) -> a < b }) } }
    }

    @Test fun reportScoresBestSetPerLiftAndGroupsByMuscle() {
        val lib = TestData.library.associateBy { it.id }
        // 80 kg man; one 22.5 kg dumbbell x 10 -> e1RM 30 -> 0.375 x body weight, between Novice (0.35) and Intermediate (0.50).
        val sets = listOf(
            TestData.set("dumbbell_bench_press", 22.5, 10, 0),
            TestData.set("dumbbell_bench_press", 20.0, 8, 1),
            TestData.set("dumbbell_bench_press", 30.0, 3, 2, warmup = true),
        )
        val r = StrengthScore.report(sets, lib, Sex.MALE, 80.0)!!
        val lift = r.lifts.single()
        assertEquals(30.0, lift.oneRepMaxKg, 1e-9)
        assertEquals(43, lift.score)
        assertEquals(StrengthLevel.NOVICE, lift.level)
        assertTrue(r.muscles.isNotEmpty() && r.muscles.all { it.score == 43 })
        assertEquals(43, r.overall)
    }

    @Test fun unscoredLiftsGiveNoReport() {
        val lib = TestData.library.associateBy { it.id }
        assertNull(StrengthScore.report(listOf(TestData.set("push_up", 0.0, 20, 0)), lib, Sex.FEMALE, 60.0))
    }
}

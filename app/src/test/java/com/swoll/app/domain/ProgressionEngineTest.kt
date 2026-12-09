package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionEngineTest {
    private val db = TestData.exercise("dumbbell_bench_press")

    @Test fun raisesWeightWhenAllSetsHitTopOfRange() {
        val w = unitToKg(25.0, Units.LB)
        val last = (0 until 3).map { TestData.set(db.id, w, 12, it) }
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, last, Units.LB)
        assertTrue(rec.increased)
        assertEquals(30.0, kgToUnit(rec.weightKg, Units.LB), 0.01)
        assertEquals(8, rec.targetReps)
    }

    @Test fun holdsWeightWhenAnySetShort() {
        val w = unitToKg(25.0, Units.LB)
        val last = listOf(TestData.set(db.id, w, 12, 0), TestData.set(db.id, w, 12, 1), TestData.set(db.id, w, 10, 2))
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, last, Units.LB)
        assertFalse(rec.increased)
        assertEquals(w, rec.weightKg, 1e-9)
        assertEquals(11, rec.targetReps)
    }

    @Test fun holdsWeightWhenWorkoutEndedEarly() {
        val w = unitToKg(25.0, Units.LB)
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, listOf(TestData.set(db.id, w, 12, 0)), Units.LB)
        assertFalse(rec.increased)
        assertEquals(w, rec.weightKg, 1e-9)
    }

    @Test fun ignoresWarmupSets() {
        val w = unitToKg(25.0, Units.LB)
        val last = listOf(TestData.set(db.id, 5.0, 5, 0, warmup = true)) + (1..3).map { TestData.set(db.id, w, 12, it) }
        assertTrue(ProgressionEngine.recommend(db, 8, 12, 3, last, Units.LB).increased)
    }

    @Test fun firstTimeUsesRoundedStartWeight() {
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, emptyList(), Units.LB)
        assertEquals(15.0, kgToUnit(rec.weightKg, Units.LB), 0.01)
    }

    private fun session(id: String, at: Long, lb: Double, vararg reps: Int) =
        reps.mapIndexed { i, r -> TestData.set(db.id, unitToKg(lb, Units.LB), r, i, sessionId = id).copy(completedAt = at + i) }

    @Test fun deloadsAfterThreeStalledSessions() {
        val history = session("a", 1_000, 50.0, 10, 9, 8) + session("b", 2_000, 50.0, 10, 9, 8) + session("c", 3_000, 50.0, 9, 9, 8)
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, history.filter { it.sessionId == "c" }, Units.LB, history)
        assertTrue(rec.deload)
        assertEquals(45.0, kgToUnit(rec.weightKg, Units.LB), 0.01)
        assertEquals(8, rec.targetReps)
    }

    @Test fun noDeloadWhileRepsStillClimb() {
        val history = session("a", 1_000, 50.0, 9, 8, 8) + session("b", 2_000, 50.0, 10, 9, 8) + session("c", 3_000, 50.0, 10, 10, 9)
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, history.filter { it.sessionId == "c" }, Units.LB, history)
        assertFalse(rec.deload)
        assertEquals(50.0, kgToUnit(rec.weightKg, Units.LB), 0.01)
    }

    @Test fun noDeloadWithFewerThanThreeSessionsAtThatWeight() {
        val history = session("a", 1_000, 45.0, 9, 9, 9) + session("b", 2_000, 50.0, 9, 9, 8) + session("c", 3_000, 50.0, 9, 9, 8)
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, history.filter { it.sessionId == "c" }, Units.LB, history)
        assertFalse(rec.deload)
    }

    @Test fun shortSessionsDontCountTowardAStall() {
        // The third session ended after one set, so it isn't evidence of a plateau.
        val history = session("a", 1_000, 50.0, 10, 9, 8) + session("b", 2_000, 50.0, 10, 9, 8) + session("c", 3_000, 50.0, 8)
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, history.filter { it.sessionId == "c" }, Units.LB, history)
        assertFalse(rec.deload)
    }

    @Test fun bodyweightNeverAddsLoad() {
        val pu = TestData.exercise("push_up")
        val rec = ProgressionEngine.recommend(pu, 5, 15, 3, (0 until 3).map { TestData.set(pu.id, 0.0, 15, it) }, Units.KG)
        assertFalse(rec.increased)
        assertEquals(0.0, rec.weightKg, 0.0)
    }

    private fun lb(v: Double) = unitToKg(v, Units.LB)
    private fun sets(weightLb: Double, vararg reps: Int, rpe: Int? = null) =
        reps.mapIndexed { i, r -> TestData.set(db.id, lb(weightLb), r, i, rpe = rpe) }

    @Test fun ladderClimbsOneSetPerSessionFirstSetFirst() {
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, sets(25.0, 9, 9, 8), Units.LB)
        assertEquals(listOf(10, 9, 8), rec.setReps)
        assertEquals(8, rec.targetReps)
        assertEquals(lb(25.0), rec.weightKg, 1e-9)
    }

    @Test fun easySessionClimbsTwoRungs() {
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, sets(25.0, 9, 9, 8, rpe = 6), Units.LB)
        assertEquals(listOf(10, 10, 8), rec.setReps)
    }

    @Test fun hardSetHoldsTheLadder() {
        val last = sets(25.0, 9, 9) + TestData.set(db.id, lb(25.0), 8, 2, rpe = 9)
        assertEquals(listOf(9, 9, 8), ProgressionEngine.recommend(db, 8, 12, 3, last, Units.LB).setReps)
    }

    @Test fun fullLadderThatFeltHardRepeatsBeforeAddingWeight() {
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, sets(25.0, 12, 12, 12, rpe = 9), Units.LB)
        assertFalse(rec.increased)
        assertEquals(lb(25.0), rec.weightKg, 1e-9)
        assertEquals(listOf(12, 12, 12), rec.setReps)
    }

    @Test fun newWeightStartsWhereTheOneRepMaxPoints() {
        // 25 lb x 12 -> e1RM 35 lb. At 30 lb that predicts 5 reps, less 2 in reserve -> 3, held at the bottom (8).
        assertEquals(listOf(8, 8, 8), ProgressionEngine.recommend(db, 8, 12, 3, sets(25.0, 12, 12, 12), Units.LB).setReps)
        // A wide range lets the estimate show: 100 x 20 -> e1RM 166.7; at 105 that is 17 reps, 15 with reserve.
        assertEquals(15, ProgressionEngine.startingReps(166.7, 105.0, 5, 20))
    }

    @Test fun shortSessionFillsMissingSetsWithItsLowest() {
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, sets(25.0, 10), Units.LB)
        assertEquals(listOf(11, 10, 10), rec.setReps)
    }

    @Test fun ladderReadsOnlyTheTopWeight() {
        val last = sets(20.0, 12) + listOf(TestData.set(db.id, lb(25.0), 9, 1), TestData.set(db.id, lb(25.0), 8, 2))
        val rec = ProgressionEngine.recommend(db, 8, 12, 3, last, Units.LB)
        assertEquals(lb(25.0), rec.weightKg, 1e-9)
        assertEquals(listOf(10, 8, 8), rec.setReps)
    }

    @Test fun unloadedLiftAtTheTopKeepsTheTop() {
        val pu = TestData.exercise("push_up")
        val last = (0 until 3).map { TestData.set(pu.id, 0.0, 15, it) }
        assertEquals(listOf(15, 15, 15), ProgressionEngine.recommend(pu, 8, 15, 3, last, Units.LB).setReps)
    }

    @Test fun oneRepMaxUsesEpley() {
        assertEquals(133.33, ProgressionEngine.estimatedOneRepMax(100.0, 10), 0.01)
        assertEquals(0.0, ProgressionEngine.estimatedOneRepMax(100.0, 0), 0.0)
    }

    @Test fun zeroPlannedSetsDoesNotThrow() {
        // A live exercise skipped after warm-ups keeps its entry with zero target sets.
        val rec = ProgressionEngine.recommend(db, 8, 12, 0, sets(25.0, 9, 9), Units.LB)
        assertEquals(emptyList<Int>(), rec.setReps)
        assertEquals(8, rec.targetReps)
    }
}

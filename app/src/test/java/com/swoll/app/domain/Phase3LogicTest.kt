package com.swoll.app.domain

import com.swoll.app.TestData
import com.swoll.app.health.RecoverySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalorieEstimatorTest {
    @Test fun scalesWithWeightAndDuration() {
        val a = CalorieEstimator.estimate(60.0, 70.0, Location.GYM, false)
        val b = CalorieEstimator.estimate(60.0, 140.0, Location.GYM, false)
        val c = CalorieEstimator.estimate(30.0, 70.0, Location.GYM, false)
        assertEquals(a.totalKcal * 2, b.totalKcal, 1e-6)
        assertEquals(a.totalKcal / 2, c.totalKcal, 1e-6)
        assertTrue(a.activeKcal < a.totalKcal)
        assertEquals(245.0, a.totalKcal, 1e-6)
    }

    @Test fun bmrUsesMifflinStJeor() {
        // 10*80 + 6.25*180 - 5*30 + 5 = 1780
        assertEquals(1780.0, CalorieEstimator.bmr(80.0, 180.0, 30, Sex.MALE)!!, 1e-6)
        assertEquals(1614.0, CalorieEstimator.bmr(80.0, 180.0, 30, Sex.FEMALE)!!, 1e-6)
    }

    @Test fun usesBmrWhenAgeAndHeightKnown() {
        val e = CalorieEstimator.estimate(60.0, 80.0, Location.GYM, false, age = 30, heightCm = 180.0, sex = Sex.MALE)
        assertEquals(3.5 * 1780.0 / 24, e.totalKcal, 1e-6)
        assertEquals(2.5 * 1780.0 / 24, e.activeKcal, 1e-6)
    }

    @Test fun classUsesItsOwnMet() {
        val yoga = CalorieEstimator.estimate(60.0, 70.0, Location.GYM, false, activity = ActivityType.YOGA)
        assertEquals(2.5 * 70.0, yoga.totalKcal, 1e-6)
    }

    @Test fun fallsBackToBodyWeightWhenStatsMissing() {
        val e = CalorieEstimator.estimate(60.0, 70.0, Location.GYM, false, age = 30, heightCm = null, sex = Sex.MALE)
        assertEquals(245.0, e.totalKcal, 1e-6)
    }
}

class ReadinessEngineTest {
    @Test fun dropsSetWhenSleepShortAndEnergyLow() {
        val r = ReadinessEngine.assess(RecoverySnapshot(sleepMinutes = 5 * 60), null, null, energy = 2, soreness = 1)
        assertEquals(ReadinessScale.REDUCE_SETS, r.scale)
        assertEquals(2, ReadinessEngine.adjustSets(3, r.scale))
    }

    @Test fun noChangeWhenMetricsMissing() {
        assertEquals(ReadinessScale.NORMAL, ReadinessEngine.assess(RecoverySnapshot(), null, null, energy = 3, soreness = 2).scale)
    }

    @Test fun reducesLoadWhenEverythingIsBad() {
        val r = ReadinessEngine.assess(RecoverySnapshot(sleepMinutes = 300, restingHeartRate = 70.0, hrvRmssdMs = 30.0), 60.0, 45.0, 1, 5)
        assertEquals(ReadinessScale.REDUCE_LOAD, r.scale)
        val w = ReadinessEngine.adjustWeightKg(unitToKg(100.0, Units.LB), r.scale, LoadType.DUMBBELL, Units.LB)
        assertEquals(90.0, kgToUnit(w, Units.LB), 0.01)
    }
}

class WorkoutSummaryBuilderTest {
    private val lib = TestData.library.associateBy { it.id }

    @Test fun detectsWeightAndRepPrs() {
        val past = listOf(
            TestData.set("dumbbell_bench_press", 10.0, 10, sessionId = "old"),
            TestData.set("goblet_squat", 12.0, 8, sessionId = "old"),
        )
        val now = listOf(
            TestData.set("dumbbell_bench_press", 12.0, 8, sessionId = "new"),
            TestData.set("goblet_squat", 12.0, 11, sessionId = "new"),
        )
        val s = WorkoutSummaryBuilder.build(now, past + now, lib, 45)
        assertEquals(setOf("dumbbell_bench_press" to PersonalRecord.Kind.WEIGHT, "goblet_squat" to PersonalRecord.Kind.REPS), s.prs.map { it.exerciseId to it.kind }.toSet())
    }

    @Test fun noPrOnFirstEverSession() {
        val now = listOf(TestData.set("dumbbell_bench_press", 12.0, 8, sessionId = "new"))
        assertTrue(WorkoutSummaryBuilder.build(now, now, lib, 30).prs.isEmpty())
    }

    @Test fun sumsVolumeExcludingWarmups() {
        val sets = listOf(
            TestData.set("goblet_squat", 10.0, 10),
            TestData.set("goblet_squat", 5.0, 10, warmup = true),
        )
        val s = WorkoutSummaryBuilder.build(sets, emptyList(), lib, 10)
        assertEquals(100.0, s.totalVolumeKg, 1e-9)
        assertEquals(1, s.workingSets)
        assertTrue(Muscle.QUADS in s.musclesTrained)
    }
}

class VolumeAnalyzerTest {
    @Test fun flagsUnderAndOverTrainedMuscles() {
        val lib = TestData.library.associateBy { it.id }
        val sets = (0 until 21).map { TestData.set("dumbbell_bench_press", 10.0, 10, it) }
        val v = VolumeAnalyzer.weekly(sets, lib).associateBy { it.muscle }
        assertEquals(MuscleVolume.Status.OVER, v.getValue(Muscle.CHEST).status)
        assertEquals(MuscleVolume.Status.OK, v.getValue(Muscle.TRICEPS).status)
        assertEquals(MuscleVolume.Status.UNDER, v.getValue(Muscle.QUADS).status)
    }
}

class WarmupRoutinesTest {
    @Test fun gymIsFiveMinutesOfCycling() {
        val drills = WarmupRoutines.forLocation(Location.GYM, null, null)
        assertEquals(300, drills.sumOf { it.seconds })
        assertTrue(drills.all { it.name.contains("cycling", ignoreCase = true) })
    }

    @Test fun homeAndBodyweightShareTheNoEquipmentRoutine() {
        assertEquals(300, WarmupRoutines.HOME.sumOf { it.seconds })
        assertEquals(WarmupRoutines.HOME, WarmupRoutines.forLocation(Location.HOME, null, null))
        assertEquals(WarmupRoutines.HOME, WarmupRoutines.forLocation(Location.BODYWEIGHT, null, null))
    }

    @Test fun savedWarmupWinsForItsLocationOnly() {
        val rower = listOf(WarmupDrill("Rowing", 300, "Easy pace."))
        assertEquals(rower, WarmupRoutines.forLocation(Location.GYM, rower, null))
        assertEquals(WarmupRoutines.HOME, WarmupRoutines.forLocation(Location.HOME, rower, null))
    }

    @Test fun builtInsPassValidationAndBadDrillsDont() {
        WarmupRoutines.validate(WarmupRoutines.GYM)
        WarmupRoutines.validate(WarmupRoutines.HOME)
        assertFalse(runCatching { WarmupRoutines.validate(emptyList()) }.isSuccess)
        assertFalse(runCatching { WarmupRoutines.validate(listOf(WarmupDrill("Bike", 5, ""))) }.isSuccess)
        assertFalse(runCatching { WarmupRoutines.validate(listOf(WarmupDrill(" ", 120, ""))) }.isSuccess)
    }
}

class TipBuilderTest {
    private val lib = TestData.library.associateBy { it.id }

    @Test fun suggestsHoldingWeightAfterHighRpe() {
        val sets = listOf(TestData.set("goblet_squat", 12.0, 10, rpe = 10))
        val tip = TipBuilder.tip(sets, lib, mapOf("goblet_squat" to 8..12), emptyList(), Units.LB)
        assertTrue(tip, tip.contains("Goblet Squat") && tip.contains("same weight"))
    }

    @Test fun congratulatesEarnedIncrease() {
        val sets = (0 until 3).map { TestData.set("goblet_squat", 12.0, 12, it, rpe = 8) }
        val tip = TipBuilder.tip(sets, lib, mapOf("goblet_squat" to 8..12), emptyList(), Units.LB)
        assertTrue(tip, tip.contains("Add 5 lb"))
    }
}

class SetPrefillTest {
    @Test fun prefillsFromPreviousSession() {
        val last = listOf(TestData.set("goblet_squat", 12.0, 10, 0), TestData.set("goblet_squat", 12.0, 9, 1))
        val p = SetPrefill.next(12.0, 8, 12, emptyList(), last, emptyList())
        assertEquals(12.0, p.weightKg, 0.0)
        assertEquals(10, p.reps)
        assertFalse(p.isWarmup)
    }

    @Test fun resetsRepsAfterWeightIncrease() {
        val last = listOf(TestData.set("goblet_squat", 12.0, 12, 0))
        assertEquals(8, SetPrefill.next(14.0, 8, 12, emptyList(), last, emptyList()).reps)
    }

    @Test fun offersWarmupsFirstThenRepeatsLastSet() {
        val warmups = listOf(WarmupSet(20.0, 8))
        assertTrue(SetPrefill.next(40.0, 5, 8, emptyList(), emptyList(), warmups).isWarmup)
        val done = listOf(TestData.set("x", 20.0, 8, warmup = true), TestData.set("x", 40.0, 6, 0))
        val p = SetPrefill.next(40.0, 5, 8, done, emptyList(), warmups)
        assertEquals(6, p.reps)
        assertFalse(p.isWarmup)
    }

    @Test fun prefillsEachSetWithItsLadderTarget() {
        val warmups = listOf(WarmupSet(6.0, 8))
        val ladder = listOf(11, 10, 10)
        assertTrue(SetPrefill.next(12.0, 8, 12, emptyList(), emptyList(), warmups, ladder).isWarmup)
        val afterWarmup = listOf(TestData.set("goblet_squat", 6.0, 8, warmup = true))
        assertEquals(11, SetPrefill.next(12.0, 8, 12, afterWarmup, emptyList(), warmups, ladder).reps)
        val afterFirst = afterWarmup + TestData.set("goblet_squat", 12.0, 11, 0)
        val second = SetPrefill.next(12.0, 8, 12, afterFirst, emptyList(), warmups, ladder)
        assertEquals(10, second.reps)
        assertEquals(12.0, second.weightKg, 0.0)
    }

    @Test fun completingWorkingSetStartsTimer() {
        assertTrue(SetPrefill.startsRestTimer(isWarmup = false))
        assertFalse(SetPrefill.startsRestTimer(isWarmup = true))
        assertFalse(SetPrefill.startsRestTimer(isWarmup = false, workoutDone = true))
    }
}

class StreakTest {
    private val today = LocalDate.of(2026, 12, 9) // a Wednesday

    @Test fun countsConsecutiveWeeks() {
        val dates = listOf(today, today.minusWeeks(1), today.minusWeeks(2), today.minusWeeks(4))
        assertEquals(3, Streak.weeks(dates, today))
    }

    @Test fun currentWeekWithoutWorkoutDoesNotBreakStreak() {
        assertEquals(2, Streak.weeks(listOf(today.minusWeeks(1), today.minusWeeks(2)), today))
    }
}

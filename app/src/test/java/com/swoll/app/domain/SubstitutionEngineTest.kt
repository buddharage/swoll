package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SubstitutionEngineTest {
    private val lib = TestData.library

    @Test fun swapsBarbellBenchToDumbbellAtHome() {
        val result = SubstitutionEngine.resolve(TestData.exercise("barbell_bench_press"), EquipmentDefaults.HOME, lib)
        assertEquals("dumbbell_bench_press", result?.id)
    }

    @Test fun takenRackStillOffersDumbbellBench() {
        val options = SubstitutionEngine.alternatives(TestData.exercise("barbell_bench_press"), EquipmentDefaults.GYM - Equipment.SQUAT_RACK, lib)
        assertTrue(options.any { it.id == "dumbbell_bench_press" })
        assertTrue(options.none { Equipment.SQUAT_RACK in it.equipment })
    }

    @Test fun keepsExerciseWhenEquipmentAvailable() {
        val original = TestData.exercise("barbell_bench_press")
        assertSame(original, SubstitutionEngine.resolve(original, EquipmentDefaults.GYM, lib))
    }

    @Test fun fallsBackToBodyweight() {
        for (id in listOf("barbell_bench_press", "lat_pulldown", "barbell_back_squat", "romanian_deadlift", "seated_cable_row")) {
            val result = SubstitutionEngine.resolve(TestData.exercise(id), EquipmentDefaults.BODYWEIGHT, lib)
            assertTrue("$id -> ${result?.id}", result != null && result.equipment.isEmpty())
            assertEquals(TestData.exercise(id).pattern, result!!.pattern)
        }
    }

    @Test fun prefersExerciseWithHistory() {
        val original = TestData.exercise("lat_pulldown")
        val ranked = SubstitutionEngine.alternatives(original, EquipmentDefaults.HOME, lib)
        val last = ranked.last()
        val reranked = SubstitutionEngine.alternatives(original, EquipmentDefaults.HOME, lib, withHistory = setOf(last.id))
        assertTrue(reranked.indexOf(last) < ranked.indexOf(last))
    }

    @Test fun accessoriesKeepTheirMuscle() {
        val result = SubstitutionEngine.resolve(TestData.exercise("triceps_pushdown"), EquipmentDefaults.HOME, lib)!!
        assertTrue(result.primaryMuscles.contains(Muscle.TRICEPS))
    }
}

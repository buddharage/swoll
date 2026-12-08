package com.swoll.app.data

import com.swoll.app.TestData
import com.swoll.app.data.db.SeedData
import com.swoll.app.domain.EquipmentDefaults
import com.swoll.app.domain.MovementPattern
import com.swoll.app.domain.SubstitutionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedDataTest {
    private val lib = TestData.library

    @Test fun everyPatternHasGymHomeAndBodyweightOption() {
        for (p in MovementPattern.entries.filter { it != MovementPattern.ISOLATION }) {
            val inPattern = lib.filter { it.pattern == p }
            assertTrue("$p gym", inPattern.any { SubstitutionEngine.fits(it, EquipmentDefaults.GYM) })
            assertTrue("$p home", inPattern.any { SubstitutionEngine.fits(it, EquipmentDefaults.HOME) })
            assertTrue("$p bodyweight", inPattern.any { it.equipment.isEmpty() })
        }
    }

    @Test fun everyExerciseHasAllFormCues() {
        for (e in lib) {
            listOf(e.setup, e.execution, e.breathing, e.mistake1, e.mistake2).forEach {
                assertTrue("${e.id} has a blank cue", it.isNotBlank())
            }
            assertTrue("${e.id} rep range", e.repRangeLow in 1..e.repRangeHigh)
            assertTrue("${e.id} muscles", e.primaryMuscles.isNotEmpty())
        }
    }

    @Test fun idsAreUnique() {
        assertEquals(lib.size, lib.map { it.id }.toSet().size)
    }

    @Test fun starterProgramReferencesOnlySeededExercises() {
        val program = SeedData.parseProgram(TestData.asset("starter_program.json"))
        val ids = lib.map { it.id }.toSet()
        program.days.flatMap { it.slots }.forEach { assertTrue(it.exerciseId, it.exerciseId in ids) }
        assertEquals(3, program.days.size)
    }

    @Test fun imagePathsExist() {
        lib.flatMap { it.imagePaths }.forEach { assertTrue(it, javaClass.classLoader!!.getResource(it) != null) }
    }
}

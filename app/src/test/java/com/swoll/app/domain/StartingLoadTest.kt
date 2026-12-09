package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartingLoadTest {
    private val dbBench = TestData.exercise("dumbbell_bench_press")
    private fun kg(ex: String, sex: Sex?, bw: Double?, age: Int?, notes: String = "") =
        StartingLoad.forExercise(TestData.exercise(ex), sex, bw, age, notes, Units.KG)

    @Test fun halfOfABeginnersOneRepMaxForSexAndWeight() {
        // Man, 80 kg, 30: 0.20 x 80 = 16 kg one-rep max per dumbbell; half is 8 kg.
        assertEquals(8.0, kg("dumbbell_bench_press", Sex.MALE, 80.0, 30).weightKg, 1e-9)
        // Woman, 60 kg, 30: 0.10 x 60 = 6 kg; half is 3, rounded down to the 2 kg step.
        assertEquals(2.0, kg("dumbbell_bench_press", Sex.FEMALE, 60.0, 30).weightKg, 1e-9)
    }

    @Test fun olderLiftersStartLowerAndAtFortyPercent() {
        // 70: factor 65/107 and 40% -> 0.20 x 80 x 0.607 x 0.4 = 3.9 kg -> 2 kg.
        assertEquals(65.0 / 107, StartingLoad.ageFactor(70), 1e-9)
        assertEquals(2.0, kg("dumbbell_bench_press", Sex.MALE, 80.0, 70).weightKg, 1e-9)
        assertTrue(kg("dumbbell_bench_press", Sex.MALE, 80.0, 70).basis.contains("65+"))
    }

    @Test fun ageCurveInterpolatesAndFlatlinesInPrime() {
        assertEquals(1.0, StartingLoad.ageFactor(33), 1e-9)
        // Two fifths of the way from 40 (1.0) to 45 (101/107).
        assertEquals(1.0 + (101.0 / 107 - 1.0) * 2 / 5, StartingLoad.ageFactor(42), 1e-9)
        assertEquals(1.0, StartingLoad.ageFactor(null), 0.0)
    }

    @Test fun highBloodPressureStartsAtFortyPercentButAsthmaDoesNot() {
        // Lat pulldown, man 80 kg, 30: 0.50 x 80 = 40 kg one-rep max.
        assertEquals(20.0, kg("lat_pulldown", Sex.MALE, 80.0, 30, "mild asthma").weightKg, 1e-9)
        assertEquals(15.0, kg("lat_pulldown", Sex.MALE, 80.0, 30, "High blood pressure, on meds").weightKg, 1e-9)
        assertEquals(2, StartingLoad.cautions("asthma; hypertension").size)
    }

    @Test fun barbellNeverGoesBelowTheEmptyBar() {
        assertEquals(20.0, kg("barbell_bench_press", Sex.FEMALE, 60.0, 30).weightKg, 1e-9)
    }

    @Test fun fallsBackToTheLibraryWithoutSexWeightOrAStandard() {
        // The library's 7.5 kg, rounded to the 2 kg dumbbell step as before.
        val library = Loading.roundKg(dbBench.startWeightKg, dbBench.loadType, Units.KG)
        assertEquals(library, kg("dumbbell_bench_press", null, 80.0, 30).weightKg, 1e-9)
        assertEquals(library, kg("dumbbell_bench_press", Sex.MALE, null, 30).weightKg, 1e-9)
        assertTrue(kg("cable_chest_press", Sex.MALE, 80.0, 30).basis.contains("library"))
    }

    @Test fun firstSessionRecommendationUsesIt() {
        val start = StartingLoad.forExercise(dbBench, Sex.FEMALE, 60.0, 30, "", Units.KG)
        val rec = ProgressionEngine.recommend(dbBench, 8, 12, 3, emptyList(), Units.KG, start = start)
        assertEquals(2.0, rec.weightKg, 1e-9)
        assertTrue(rec.reason.contains("beginner"))
    }
}

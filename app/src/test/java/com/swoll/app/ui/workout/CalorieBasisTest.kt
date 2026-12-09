package com.swoll.app.ui.workout

import com.swoll.app.domain.Sex
import org.junit.Assert.assertEquals
import org.junit.Test

class CalorieBasisTest {
    @Test fun nothingMissingWhenAllStatsKnown() {
        assertEquals(emptyList<String>(), missingForCalories(80.0, 180.0, 30, Sex.MALE))
    }

    @Test fun namesEachMissingStat() {
        assertEquals(listOf("weight", "height", "date of birth", "sex"), missingForCalories(null, null, null, null))
    }
}

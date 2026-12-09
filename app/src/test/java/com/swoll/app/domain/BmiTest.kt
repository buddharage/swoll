package com.swoll.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BmiTest {
    @Test fun fromWeightAndHeight() {
        // 214.5 lb at 6'2" (74 in).
        assertEquals(27.5, Bmi.of(unitToKg(214.5, Units.LB), 74 * 2.54)!!, 0.05)
    }

    @Test fun needsBothValues() {
        assertNull(Bmi.of(null, 188.0))
        assertNull(Bmi.of(90.0, null))
    }
}

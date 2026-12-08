package com.swoll.app.domain

import com.swoll.app.TestData
import org.junit.Assert.assertTrue
import org.junit.Test

class RestDefaultsTest {
    @Test fun compoundLongerThanAccessory() {
        assertTrue(RestDefaults.seconds(TestData.exercise("barbell_back_squat")) > RestDefaults.seconds(TestData.exercise("dumbbell_curl")))
    }
}

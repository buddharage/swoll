package com.swoll.app.domain

/** Health Connect has no BMI record, so it's worked out from weight and the profile's height. */
object Bmi {
    fun of(weightKg: Double?, heightCm: Double?): Double? {
        if (weightKg == null || heightCm == null || heightCm <= 0.0) return null
        val m = heightCm / 100
        return weightKg / (m * m)
    }
}

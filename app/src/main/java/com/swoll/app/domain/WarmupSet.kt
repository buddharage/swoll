package com.swoll.app.domain

import kotlinx.serialization.Serializable

/** A warm-up set Coach planned before an exercise's working sets. The app adds none on its own. */
@Serializable
data class WarmupSet(val weightKg: Double, val reps: Int)

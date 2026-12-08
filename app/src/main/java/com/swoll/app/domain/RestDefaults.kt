package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity

object RestDefaults {
    const val COMPOUND_SECONDS = 150
    const val BODYWEIGHT_COMPOUND_SECONDS = 90
    const val ACCESSORY_SECONDS = 75

    fun seconds(exercise: ExerciseEntity): Int = when {
        exercise.isCompound && Loading.isLoaded(exercise.loadType) && exercise.loadType != LoadType.TIMED -> COMPOUND_SECONDS
        exercise.isCompound -> BODYWEIGHT_COMPOUND_SECONDS
        else -> ACCESSORY_SECONDS
    }
}

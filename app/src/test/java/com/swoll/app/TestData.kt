package com.swoll.app

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SeedData
import com.swoll.app.data.db.SetLogEntity

object TestData {
    fun asset(name: String): String =
        requireNotNull(javaClass.classLoader!!.getResource(name)) { "missing test resource $name" }.readText()

    val library: List<ExerciseEntity> by lazy { SeedData.parseExercises(asset("exercises.json")) }

    fun exercise(id: String): ExerciseEntity = library.first { it.id == id }

    fun set(exerciseId: String, weightKg: Double, reps: Int, index: Int = 0, warmup: Boolean = false, rpe: Int? = null, sessionId: String = "s1") =
        SetLogEntity(
            sessionId = sessionId, sessionExerciseId = "se-$exerciseId", exerciseId = exerciseId,
            setIndex = index, weightKg = weightKg, reps = reps, isWarmup = warmup, rpe = rpe,
        )
}

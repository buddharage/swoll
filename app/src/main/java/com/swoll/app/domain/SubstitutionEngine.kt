package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity

/**
 * Picks a biomechanically equivalent exercise that fits the available equipment.
 * Candidates must share the movement pattern; accessories must also share a primary muscle.
 */
object SubstitutionEngine {

    fun fits(exercise: ExerciseEntity, available: Set<Equipment>): Boolean = available.containsAll(exercise.equipment)

    /** Returns [original] when it already fits, otherwise the best-ranked alternative, or null if none fits. */
    fun resolve(
        original: ExerciseEntity,
        available: Set<Equipment>,
        library: List<ExerciseEntity>,
        withHistory: Set<String> = emptySet(),
        jointFriendlyOnly: Boolean = false,
    ): ExerciseEntity? {
        if (fits(original, available) && (!jointFriendlyOnly || original.jointFriendly)) return original
        return alternatives(original, available, library, withHistory, jointFriendlyOnly = jointFriendlyOnly).firstOrNull()
    }

    /** Ranked alternatives, best first, never including [original] or anything in [exclude]. */
    fun alternatives(
        original: ExerciseEntity,
        available: Set<Equipment>,
        library: List<ExerciseEntity>,
        withHistory: Set<String> = emptySet(),
        exclude: Set<String> = emptySet(),
        jointFriendlyOnly: Boolean = false,
    ): List<ExerciseEntity> = library
        .asSequence()
        .filter { it.id != original.id && it.id !in exclude }
        .filter { it.pattern == original.pattern && fits(it, available) }
        .filter { !jointFriendlyOnly || it.jointFriendly }
        .filter { original.pattern != MovementPattern.ISOLATION || it.primaryMuscles.any(original.primaryMuscles::contains) }
        .map { it to score(original, it, withHistory) }
        .sortedWith(compareByDescending<Pair<ExerciseEntity, Int>> { it.second }.thenBy { it.first.name })
        .map { it.first }
        .toList()

    private fun score(original: ExerciseEntity, candidate: ExerciseEntity, withHistory: Set<String>): Int {
        var s = 3 * candidate.primaryMuscles.count(original.primaryMuscles::contains)
        s += candidate.secondaryMuscles.count(original.secondaryMuscles::contains)
        s += candidate.equipment.count(original.equipment::contains)
        if (candidate.isCompound == original.isCompound) s += 1
        if (candidate.id in withHistory) s += 2
        return s
    }
}

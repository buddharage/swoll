package com.swoll.app.domain

import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.SetLogEntity

data class PersonalRecord(val exerciseId: String, val exerciseName: String, val kind: Kind, val weightKg: Double, val reps: Int) {
    enum class Kind { WEIGHT, REPS }
}

data class WorkoutSummary(
    val totalVolumeKg: Double,
    val workingSets: Int,
    val durationMinutes: Long,
    val musclesTrained: List<Muscle>,
    val prs: List<PersonalRecord>,
)

object WorkoutSummaryBuilder {

    /**
     * @param history every earlier working set (other sessions) for the exercises in this session.
     */
    fun build(
        sessionSets: List<SetLogEntity>,
        history: List<SetLogEntity>,
        exercises: Map<String, ExerciseEntity>,
        durationMinutes: Long,
    ): WorkoutSummary {
        val working = sessionSets.filter { !it.isWarmup && it.deletedAt == null }
        val volume = working.sumOf { it.weightKg * it.reps }
        val muscles = working.mapNotNull { exercises[it.exerciseId] }.flatMap { it.primaryMuscles }.distinct()
        val prs = working.groupBy { it.exerciseId }.flatMap { (id, sets) ->
            val ex = exercises[id] ?: return@flatMap emptyList()
            val past = history.filter { it.exerciseId == id && !it.isWarmup && it.sessionId != sets.first().sessionId }
            if (past.isEmpty()) return@flatMap emptyList()
            val out = mutableListOf<PersonalRecord>()
            val best = sets.maxWith(compareBy<SetLogEntity> { it.weightKg }.thenBy { it.reps })
            val pastMaxWeight = past.maxOf { it.weightKg }
            if (Loading.isLoaded(ex.loadType) && best.weightKg > pastMaxWeight + 1e-6) {
                out += PersonalRecord(id, ex.name, PersonalRecord.Kind.WEIGHT, best.weightKg, best.reps)
            } else {
                // Rep PR: more reps than ever at this weight or heavier.
                val repBest = sets.maxWith(compareBy<SetLogEntity> { it.reps }.thenBy { it.weightKg })
                val pastAtOrAbove = past.filter { it.weightKg >= repBest.weightKg - 1e-6 }.maxOfOrNull { it.reps }
                if (pastAtOrAbove != null && repBest.reps > pastAtOrAbove) {
                    out += PersonalRecord(id, ex.name, PersonalRecord.Kind.REPS, repBest.weightKg, repBest.reps)
                }
            }
            out
        }
        return WorkoutSummary(volume, working.size, durationMinutes, muscles, prs)
    }
}

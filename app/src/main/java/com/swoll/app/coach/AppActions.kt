package com.swoll.app.coach

import com.swoll.app.AppContainer
import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.ProgramSpec
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Loading
import com.swoll.app.domain.Location
import com.swoll.app.domain.MovementPattern
import com.swoll.app.domain.ProgramSource
import com.swoll.app.domain.Units
import com.swoll.app.domain.VolumeAnalyzer
import com.swoll.app.domain.kgToUnit
import com.swoll.app.domain.unitToKg
import com.swoll.app.timer.RestTimer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

/**
 * Everything the app can do, in one place, so the screens and Coach drive the same code.
 * Weights cross this boundary in the user's units; storage stays in kg.
 */
class AppActions(private val c: AppContainer) {

    /** Set by the UI so Coach can move the user to a screen. */
    @Volatile var navigate: (String) -> Unit = {}

    private suspend fun units(): Units = c.profile.get().units
    private fun r1(v: Double) = (v * 10).roundToInt() / 10.0
    private suspend fun w(kg: Double) = r1(kgToUnit(kg, units()))

    // ------------------------------------------------------------------ reads

    suspend fun profile(): JsonElement {
        val p = c.profile.get()
        return buildJsonObject {
            put("name", p.name); put("goals", p.goals); put("experience", p.experience)
            put("days_per_week", p.daysPerWeek); put("session_minutes", p.sessionMinutes)
            put("injuries", p.injuries); put("units", p.units.name.lowercase())
            put("current_location", p.currentLocation.name)
            p.bodyWeightKg?.let { put("body_weight", w(it)) }
            put("onboarded", p.onboarded)
            put("equipment", buildJsonObject {
                Location.entries.forEach { loc ->
                    putJsonArray(loc.name) { c.profile.equipment(loc).forEach { add(it.name) } }
                }
            })
        }
    }

    suspend fun todayPlan(location: Location?): JsonElement {
        val loc = location ?: c.profile.get().currentLocation
        val plan = c.workouts.plan(loc)
        return buildJsonObject {
            put("location", loc.name)
            put("day", plan.day?.day?.name ?: "none")
            put("day_id", plan.day?.day?.id ?: "")
            putJsonArray("exercises") {
                plan.items.forEach { i ->
                    add(buildJsonObject {
                        put("exercise_id", i.exercise.id); put("name", i.exercise.name)
                        if (i.substituted) put("swapped_from", i.original.name)
                        put("sets", i.sets); put("reps", "${i.repLow}-${i.repHigh}")
                        if (Loading.isLoaded(i.exercise.loadType)) put("weight", w(i.recommendation.weightKg))
                        put("progression_note", i.recommendation.reason)
                    })
                }
            }
        }
    }

    suspend fun program(): JsonElement {
        val full = c.programs.active() ?: return JsonPrimitive("No active program")
        val lib = c.workouts.library()
        return buildJsonObject {
            put("name", full.program.name); put("weeks", full.program.weeks); put("description", full.program.description)
            putJsonArray("days") {
                full.days.forEach { d ->
                    add(buildJsonObject {
                        put("day_id", d.day.id); put("name", d.day.name); put("focus", d.day.focus)
                        putJsonArray("slots") {
                            d.slots.forEach { s ->
                                add(buildJsonObject {
                                    put("slot_id", s.id); put("exercise_id", s.exerciseId); put("name", lib[s.exerciseId]?.name ?: s.exerciseId)
                                    put("sets", s.sets); put("rep_low", s.repLow); put("rep_high", s.repHigh)
                                })
                            }
                        }
                    })
                }
            }
        }
    }

    suspend fun exerciseHistory(exerciseId: String, limitSessions: Int): JsonElement {
        exercise(exerciseId)
        val bySession = c.workouts.history(exerciseId).filter { !it.isWarmup }.groupBy { it.sessionId }.values
            .sortedByDescending { s -> s.maxOf { it.completedAt } }.take(limitSessions.coerceIn(1, 20))
        return buildJsonArray {
            bySession.forEach { sets ->
                add(buildJsonObject {
                    put("date", java.time.Instant.ofEpochMilli(sets.first().completedAt).toString().take(10))
                    putJsonArray("sets") { sets.forEach { s -> add("${w(s.weightKg)} x ${s.reps}" + (s.rpe?.let { " @RPE$it" } ?: "")) } }
                })
            }
        }
    }

    suspend fun personalRecords(): JsonElement {
        val lib = c.workouts.library()
        return buildJsonArray {
            c.db.sets().exercisesWithHistory().forEach { id ->
                val sets = c.workouts.history(id).filter { !it.isWarmup }
                val best = sets.maxWithOrNull(compareBy({ it.weightKg }, { it.reps })) ?: return@forEach
                val mostReps = sets.maxBy { it.reps }
                add(buildJsonObject {
                    put("exercise", lib[id]?.name ?: id)
                    put("heaviest", "${w(best.weightKg)} x ${best.reps}")
                    put("most_reps", "${mostReps.reps} @ ${w(mostReps.weightKg)}")
                })
            }
        }
    }

    suspend fun weeklyVolume(): JsonElement = buildJsonArray {
        VolumeAnalyzer.weekly(c.workouts.weekSets(), c.workouts.library()).forEach {
            add(buildJsonObject { put("muscle", it.muscle.label); put("sets", r1(it.sets)); put("status", it.status.name) })
        }
    }

    suspend fun recovery(): JsonElement {
        val t = c.health.today()
        val b = c.health.baseline()
        return buildJsonObject {
            t.sleepMinutes?.let { put("sleep_hours", r1(it / 60.0)) }
            t.restingHeartRate?.let { put("resting_hr", it) }
            t.hrvRmssdMs?.let { put("hrv_ms", it) }
            t.steps?.let { put("steps_today", it) }
            b.restingHr?.let { put("resting_hr_14d_avg", r1(it)) }
            b.hrv?.let { put("hrv_14d_avg", r1(it)) }
            if (t.isEmpty) put("note", "No Health Connect data for today.")
        }
    }

    suspend fun searchExercises(query: String?, pattern: MovementPattern?, location: Location?, jointFriendlyOnly: Boolean): JsonElement {
        val equipment = location?.let { c.profile.equipment(it) }
        return buildJsonArray {
            c.workouts.library().values.asSequence()
                .filter { query == null || it.name.contains(query, ignoreCase = true) || it.primaryMuscles.any { m -> m.label.contains(query, true) } }
                .filter { pattern == null || it.pattern == pattern }
                .filter { equipment == null || equipment.containsAll(it.equipment) }
                .filter { !jointFriendlyOnly || it.jointFriendly }
                .sortedBy { it.name }.take(40)
                .forEach { add(brief(it)) }
        }
    }

    fun brief(e: ExerciseEntity) = buildJsonObject {
        put("exercise_id", e.id); put("name", e.name); put("pattern", e.pattern.name)
        put("primary", e.primaryMuscles.joinToString { it.label })
        put("equipment", e.equipment.joinToString { it.name }.ifEmpty { "none" })
        put("joint_friendly", e.jointFriendly)
        put("default_reps", "${e.repRangeLow}-${e.repRangeHigh}")
    }

    suspend fun formCues(exerciseId: String): JsonElement {
        val e = exercise(exerciseId)
        return buildJsonObject {
            put("name", e.name); put("setup", e.setup); put("execution", e.execution); put("breathing", e.breathing)
            putJsonArray("common_mistakes") { add(e.mistake1); add(e.mistake2) }
        }
    }

    suspend fun liveWorkout(): JsonElement {
        val live = c.workouts.live() ?: return JsonPrimitive("No workout in progress")
        return buildJsonObject {
            put("name", live.session.name); put("location", live.session.location.name)
            put("minutes_elapsed", ((System.currentTimeMillis() - live.session.startedAt) / 60_000).toInt())
            put("readiness", live.session.readiness.name)
            putJsonArray("exercises") {
                live.exercises.forEach { e ->
                    add(buildJsonObject {
                        put("session_exercise_id", e.entry.id); put("exercise_id", e.exercise.id); put("name", e.exercise.name)
                        put("target_sets", e.entry.targetSets); put("reps", "${e.entry.repLow}-${e.entry.repHigh}")
                        e.entry.targetWeightKg?.takeIf { Loading.isLoaded(e.exercise.loadType) }?.let { put("target_weight", w(it)) }
                        put("rest_seconds", e.restSeconds)
                        putJsonArray("logged") {
                            e.sets.forEach { s -> add(buildJsonObject { put("set_id", s.id); put("text", "${if (s.isWarmup) "warm-up " else ""}${w(s.weightKg)} x ${s.reps}") }) }
                        }
                        put("complete", e.complete)
                    })
                }
            }
        }
    }

    suspend fun alternatives(sessionExerciseId: String, jointFriendlyOnly: Boolean, unavailable: Set<Equipment>): JsonElement =
        JsonArray(c.workouts.alternatives(sessionExerciseId, jointFriendlyOnly, unavailable).take(6).map { brief(it) })

    // ------------------------------------------------------------------ writes

    suspend fun saveProfile(args: ProfileUpdate): JsonElement {
        val p = c.profile.update { p ->
            p.copy(
                name = args.name ?: p.name, goals = args.goals ?: p.goals,
                daysPerWeek = args.daysPerWeek?.coerceIn(1, 7) ?: p.daysPerWeek,
                sessionMinutes = args.sessionMinutes?.coerceIn(10, 180) ?: p.sessionMinutes,
                injuries = args.injuries ?: p.injuries, units = args.units ?: p.units,
                bodyWeightKg = args.bodyWeight?.let { unitToKg(it, args.units ?: p.units) } ?: p.bodyWeightKg,
                onboarded = args.markOnboarded ?: p.onboarded,
            )
        }
        args.homeEquipment?.let { c.profile.setEquipment(Location.HOME, it) }
        args.gymEquipment?.let { c.profile.setEquipment(Location.GYM, it) }
        return JsonPrimitive("Saved profile for ${p.name.ifBlank { "you" }}.")
    }

    suspend fun saveProgram(spec: ProgramSpec): JsonElement {
        validateProgram(spec)
        val program = c.programs.save(spec, ProgramSource.COACH)
        return JsonPrimitive("Saved and activated \"${program.name}\" (${spec.days.size} days/week, ${spec.weeks} weeks).")
    }

    fun validateProgram(spec: ProgramSpec) {
        require(spec.days.size in 1..7) { "A program needs 1 to 7 days" }
        require(spec.weeks in 1..52) { "weeks must be 1 to 52" }
        spec.days.forEach { d ->
            require(d.slots.size in 1..12) { "${d.name} needs 1 to 12 exercises" }
            d.slots.forEach { s ->
                require(s.sets in 1..8) { "${s.exerciseId}: sets must be 1 to 8" }
                require(s.repLow in 1..s.repHigh && s.repHigh <= 100) { "${s.exerciseId}: invalid rep range" }
            }
        }
    }

    suspend fun editProgramSlot(slotId: String, exerciseId: String?, sets: Int?, repLow: Int?, repHigh: Int?): JsonElement {
        val s = c.programs.editSlot(slotId, exerciseId, sets, repLow, repHigh)
        return JsonPrimitive("Slot now ${exercise(s.exerciseId).name} ${s.sets} x ${s.repLow}-${s.repHigh}.")
    }

    suspend fun setLocation(location: Location): JsonElement {
        c.profile.setLocation(location)
        return todayPlan(location)
    }

    suspend fun startWorkout(location: Location?): JsonElement {
        val loc = location ?: c.profile.get().currentLocation
        if (location != null) c.profile.setLocation(location)
        c.workouts.start(loc, com.swoll.app.domain.ReadinessScale.NORMAL, null, null)
        navigate("workout")
        return liveWorkout()
    }

    suspend fun logSet(sessionExerciseId: String, weight: Double, reps: Int, rpe: Int?, warmup: Boolean): JsonElement {
        val s = c.workouts.logSet(sessionExerciseId, unitToKg(weight, units()), reps, rpe, warmup)
        return JsonPrimitive("Logged ${if (warmup) "warm-up" else "set ${s.setIndex + 1}"}: ${w(s.weightKg)} x ${s.reps}.")
    }

    suspend fun editSet(setId: String, weight: Double?, reps: Int?, rpe: Int?): JsonElement {
        val s = c.workouts.editSet(setId, weight?.let { unitToKg(it, units()) }, reps, rpe)
        return JsonPrimitive("Set updated: ${w(s.weightKg)} x ${s.reps}.")
    }

    suspend fun swapExercise(sessionExerciseId: String, exerciseId: String): JsonElement {
        val e = c.workouts.swap(sessionExerciseId, exerciseId)
        return JsonPrimitive("Swapped to ${exercise(e.exerciseId).name} for ${e.targetSets} sets of ${e.repLow}-${e.repHigh}" +
            (e.targetWeightKg?.takeIf { it > 0 }?.let { " at ${w(it)} ${units().name.lowercase()}" } ?: "") + ".")
    }

    suspend fun compressWorkout(minutesLeft: Int): JsonElement {
        val r = c.workouts.compress(minutesLeft.coerceIn(5, 180))
        return buildJsonObject {
            putJsonArray("changes") { r.changes.forEach { add(it) } }
            put("estimated_minutes_remaining", r.estimatedMinutes)
            put("fits", r.fits)
        }
    }

    suspend fun finishWorkout(): JsonElement {
        val r = c.workouts.finish()
        c.lastFinish = r
        RestTimer.stop()
        navigate("summary")
        return buildJsonObject {
            put("total_weight_lifted", w(r.summary.totalVolumeKg)); put("working_sets", r.summary.workingSets)
            put("minutes", r.summary.durationMinutes)
            putJsonArray("prs") { r.summary.prs.forEach { add("${it.exerciseName} ${it.kind.name.lowercase()} PR") } }
            put("saved_to_health_connect", r.savedToHealthConnect)
        }
    }

    fun startRestTimer(seconds: Int, label: String): JsonElement {
        RestTimer.start(c.context, label, seconds.coerceIn(10, 600))
        return JsonPrimitive("Rest timer started for $seconds seconds.")
    }

    suspend fun setUnits(units: Units): JsonElement {
        c.profile.setUnits(units)
        return JsonPrimitive("Units set to ${units.name.lowercase()}.")
    }

    fun openScreen(screen: String): JsonElement {
        navigate(screen)
        return JsonPrimitive("Opened $screen.")
    }

    private suspend fun exercise(id: String) = requireNotNull(c.workouts.library()[id]) { "Unknown exercise_id \"$id\". Use search_exercises to find valid ids." }
}

data class ProfileUpdate(
    val name: String? = null,
    val goals: String? = null,
    val daysPerWeek: Int? = null,
    val sessionMinutes: Int? = null,
    val injuries: String? = null,
    val units: Units? = null,
    val bodyWeight: Double? = null,
    val homeEquipment: Set<Equipment>? = null,
    val gymEquipment: Set<Equipment>? = null,
    val markOnboarded: Boolean? = null,
)

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

package com.swoll.app.coach

import com.swoll.app.AppContainer
import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.ProgramSpec
import com.swoll.app.data.db.SlotSpec
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Loading
import com.swoll.app.domain.Location
import com.swoll.app.domain.MovementPattern
import com.swoll.app.domain.ProgramSource
import com.swoll.app.domain.Units
import com.swoll.app.domain.VolumeAnalyzer
import com.swoll.app.domain.WarmupRoutines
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
            val hcKg = c.health.latestWeightKg()
            (hcKg ?: p.bodyWeightKg)?.let { put("body_weight", w(it)); put("body_weight_source", if (hcKg != null) "Health Connect" else "entered by user") }
            c.health.latestBodyFatPct()?.let { put("body_fat_percent", r1(it)) }
            com.swoll.app.domain.Bmi.of(hcKg ?: p.bodyWeightKg, p.heightCm)?.let { put("bmi", r1(it)) }
            p.age?.let { put("age", it) }
            p.birthDate?.let { put("birth_date", it) }
            p.sex?.let { put("sex", it.name) }
            p.heightCm?.let { put(if (p.units == Units.LB) "height_inches" else "height_cm", r1(if (p.units == Units.LB) it / 2.54 else it)) }
            put("onboarded", p.onboarded)
            put("equipment", buildJsonObject {
                Location.entries.forEach { loc ->
                    putJsonArray(loc.name) { c.profile.equipment(loc).forEach { add(it.name) } }
                }
            })
            put("warmups", buildJsonObject {
                listOf(Location.GYM to p.gymWarmup, Location.HOME to p.homeWarmup).forEach { (loc, saved) ->
                    put(loc.name, buildJsonObject {
                        put("source", if (saved != null) "saved" else "built-in")
                        putJsonArray("drills") {
                            WarmupRoutines.forLocation(loc, p.gymWarmup, p.homeWarmup).forEach { d ->
                                add(buildJsonObject { put("name", d.name); put("seconds", d.seconds); put("cue", d.cue) })
                            }
                        }
                    })
                }
            })
        }
    }

    suspend fun todayPlan(location: Location?, dayId: String? = null): JsonElement {
        val loc = location ?: c.profile.get().currentLocation
        val plan = c.workouts.plan(loc, checkDay(dayId))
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
                        putJsonArray("set_reps") { i.recommendation.setReps.forEach { add(it) } }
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

    suspend fun muscleRecovery(): JsonElement = buildJsonArray {
        c.workouts.muscleRecovery().filter { it.percent < 100 }.forEach {
            add(buildJsonObject { put("muscle", it.muscle.label); put("recovered_percent", it.percent) })
        }
    }

    suspend fun recovery(): JsonElement {
        val t = c.health.today()
        val b = c.health.baseline()
        return buildJsonObject {
            t.sleepMinutes?.let { put("sleep_hours", r1(it / 60.0)) }
            t.restingHeartRate?.let { put("resting_hr", it) }
            t.hrvRmssdMs?.let { put("hrv_ms", it) }
            t.avgHeartRate?.let { put("avg_hr_24h", r1(it)) }
            t.steps?.let { put("steps_today", it) }
            b.restingHr?.let { put("resting_hr_14d_avg", r1(it)) }
            b.hrv?.let { put("hrv_14d_avg", r1(it)) }
            if (t.isEmpty) put("note", "No Health Connect data for today.")
        }
    }

    /** Every Health Connect metric per day, newest first; refreshes from Health Connect first when it can. */
    suspend fun health(days: Int): JsonElement {
        runCatching { c.health.refreshDays() }
        return buildJsonArray {
            c.health.healthDays(days.coerceIn(1, 90).toLong() - 1).reversed().forEach { d ->
                add(buildJsonObject { put("date", d.id); d.data.forEach { (k, v) -> put(k, v) } })
            }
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
                .forEach { e ->
                    val start = c.workouts.startingLoad(e)
                    add(JsonObject(brief(e) + buildJsonObject {
                        if (Loading.isLoaded(e.loadType)) { put("starting_weight", w(start.weightKg)); put("starting_weight_basis", start.basis) }
                    }))
                }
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
            put("session_id", live.session.id); put("name", live.session.name); put("location", live.session.location.name)
            put("minutes_elapsed", ((System.currentTimeMillis() - live.session.startedAt) / 60_000).toInt().coerceAtMost(com.swoll.app.data.repo.MAX_WORKOUT_MINUTES))
            put("readiness", live.session.readiness.name)
            putJsonArray("exercises") {
                live.exercises.forEach { e ->
                    add(buildJsonObject {
                        put("session_exercise_id", e.entry.id); put("exercise_id", e.exercise.id); put("name", e.exercise.name)
                        put("target_sets", e.entry.targetSets); put("reps", "${e.entry.repLow}-${e.entry.repHigh}")
                        e.entry.targetWeightKg?.takeIf { Loading.isLoaded(e.exercise.loadType) }?.let { put("target_weight", w(it)) }
                        put("rest_seconds", e.restSeconds)
                        putJsonArray("set_reps") { e.setReps.forEach { add(it) } }
                        if (e.warmups.isNotEmpty()) put("warmup_sets", warmupJson(e.warmups))
                        putJsonArray("logged") {
                            e.sets.forEach { s -> add(buildJsonObject { put("set_id", s.id); put("text", "${if (s.isWarmup) "warm-up " else ""}${w(s.weightKg)} x ${s.reps}") }) }
                        }
                        put("complete", e.complete)
                    })
                }
            }
        }
    }

    suspend fun strengthScore(): JsonElement {
        val r = c.workouts.strength()
        val report = r.report ?: return JsonPrimitive(
            if (r.missing.isNotEmpty()) "No score: the profile has no ${r.missing.joinToString(" or ")}. Ask for it and save it with save_profile."
            else "No score yet: nothing logged in the last 90 days has a published standard.",
        )
        return buildJsonObject {
            put("overall", report.overall); put("level", report.level.label)
            put("scale", "0-100; Beginner 20, Novice 40, Intermediate 60, Advanced 80, Elite 100, against Strength Level standards for the user's sex and body weight")
            putJsonArray("muscles") { report.muscles.forEach { m -> add(buildJsonObject { put("muscle", m.muscle.label); put("score", m.score); put("level", m.level.label); put("best_lift", m.bestLift) }) } }
            putJsonArray("lifts") {
                report.lifts.forEach { l ->
                    add(buildJsonObject {
                        put("exercise", l.exercise.name); put("estimated_one_rep_max", w(l.oneRepMaxKg))
                        put("times_body_weight", r1(l.ratio)); put("score", l.score); put("level", l.level.label)
                    })
                }
            }
        }
    }

    suspend fun alternatives(sessionExerciseId: String, jointFriendlyOnly: Boolean, unavailable: Set<Equipment>): JsonElement =
        JsonArray(c.workouts.alternatives(sessionExerciseId, jointFriendlyOnly, unavailable).take(6).map { brief(it) })

    // ------------------------------------------------------------------ writes

    suspend fun saveProfile(args: ProfileUpdate): JsonElement {
        val lb = (args.units ?: c.profile.get().units) == Units.LB
        val dob = args.birthDate?.let { d -> requireNotNull(runCatching { java.time.LocalDate.parse(d) }.getOrNull()) { "birth_date must be YYYY-MM-DD" } }
        dob?.let { require(java.time.Period.between(it, java.time.LocalDate.now()).years in 10..100) { "birth_date gives an age outside 10 to 100" } }
        args.height?.let { require(if (lb) it in 36.0..96.0 else it in 90.0..245.0) { if (lb) "height is in inches (36 to 96), e.g. 70 for 5'10\"" else "height is in cm (90 to 245)" } }
        args.bodyWeight?.let { require(if (lb) it in 50.0..700.0 else it in 20.0..320.0) { "body_weight looks out of range for ${if (lb) "lb" else "kg"}" } }
        val clear = args.clear.orEmpty()
        val unknown = clear - setOf("birth_date", "sex", "height", "body_weight", "gym_warmup", "home_warmup")
        require(unknown.isEmpty()) { "clear accepts birth_date, sex, height, body_weight, gym_warmup and home_warmup, not ${unknown.joinToString()}" }
        args.gymWarmup?.let(WarmupRoutines::validate)
        args.homeWarmup?.let(WarmupRoutines::validate)
        require(args.currentLocation != Location.BODYWEIGHT) { "current_location is GYM or HOME; start_workout with BODYWEIGHT for a one-off" }
        val p = c.profile.update { p ->
            p.copy(
                name = args.name ?: p.name, goals = args.goals ?: p.goals, experience = args.experience ?: p.experience,
                currentLocation = args.currentLocation ?: p.currentLocation,
                daysPerWeek = args.daysPerWeek?.coerceIn(1, 7) ?: p.daysPerWeek,
                sessionMinutes = args.sessionMinutes?.coerceIn(10, 180) ?: p.sessionMinutes,
                injuries = args.injuries ?: p.injuries, units = args.units ?: p.units,
                bodyWeightKg = if ("body_weight" in clear) null else args.bodyWeight?.let { unitToKg(it, args.units ?: p.units) } ?: p.bodyWeightKg,
                birthDate = if ("birth_date" in clear) null else dob?.toString() ?: p.birthDate,
                birthYear = if ("birth_date" in clear) null else dob?.year ?: p.birthYear,
                sex = if ("sex" in clear) null else args.sex ?: p.sex,
                heightCm = if ("height" in clear) null else args.height?.let { if ((args.units ?: p.units) == Units.LB) it * 2.54 else it } ?: p.heightCm,
                onboarded = args.markOnboarded ?: p.onboarded,
                gymWarmup = if ("gym_warmup" in clear) null else args.gymWarmup ?: p.gymWarmup,
                homeWarmup = if ("home_warmup" in clear) null else args.homeWarmup ?: p.homeWarmup,
            )
        }
        args.homeEquipment?.let { c.profile.setEquipment(Location.HOME, it) }
        args.gymEquipment?.let { c.profile.setEquipment(Location.GYM, it) }
        // Health Connect's latest weigh-in wins over the profile value wherever the app shows or uses weight.
        val overridden = args.bodyWeight != null && c.health.latestWeightKg() != null
        return JsonPrimitive("Saved profile for ${p.name.ifBlank { "you" }}." +
            if (overridden) " Health Connect has a newer weigh-in, so the app keeps using that weight; log new weights in Health Connect." else "")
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

    suspend fun editProgramSlot(slotId: String, exerciseId: String?, sets: Int?, repLow: Int?, repHigh: Int?, notes: String? = null): JsonElement {
        val s = c.programs.editSlot(slotId, exerciseId, sets, repLow, repHigh, notes)
        return JsonPrimitive("Slot now ${exercise(s.exerciseId).name} ${s.sets} x ${s.repLow}-${s.repHigh}.")
    }

    suspend fun editProgram(name: String?, description: String?, weeks: Int?): JsonElement {
        val p = c.programs.editProgram(name, description, weeks)
        return JsonPrimitive("Program is now \"${p.name}\", ${p.weeks} weeks.")
    }

    suspend fun editProgramDay(dayId: String, name: String?, focus: String?): JsonElement {
        val d = c.programs.editDay(dayId, name, focus)
        return JsonPrimitive("Day renamed to \"${d.name}\"" + (d.focus.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + ".")
    }

    suspend fun addProgramSlot(dayId: String, exerciseId: String, sets: Int, repLow: Int, repHigh: Int, notes: String, position: Int?): JsonElement {
        val s = c.programs.addSlot(dayId, exerciseId, sets, repLow, repHigh, notes, position)
        return JsonPrimitive("Added ${exercise(s.exerciseId).name} ${s.sets} x ${s.repLow}-${s.repHigh} as exercise ${s.position + 1}.")
    }

    suspend fun removeProgramSlot(slotId: String): JsonElement {
        val s = c.programs.removeSlot(slotId)
        return JsonPrimitive("Removed ${exercise(s.exerciseId).name} from the program.")
    }

    suspend fun setLocation(location: Location): JsonElement {
        c.profile.setLocation(location)
        return todayPlan(location)
    }

    /** [energy] and [soreness] are the Today check-in (1 to 5); together they can trim the session like the check-in does. */
    suspend fun startWorkout(location: Location?, dayId: String? = null, energy: Int? = null, soreness: Int? = null): JsonElement {
        val loc = location ?: c.profile.get().currentLocation
        val day = checkDay(dayId)
        val scale = readiness(energy, soreness)
        // A no-equipment workout is a one-off; the saved location stays Gym or Home for the Today screen.
        if (location != null && location != Location.BODYWEIGHT) c.profile.setLocation(location)
        c.workouts.start(loc, scale, energy, soreness, day)
        navigate("workout")
        return liveWorkout()
    }

    suspend fun startOneOffWorkout(name: String, exercises: List<SlotSpec>, location: Location?, energy: Int?, soreness: Int?): JsonElement {
        val loc = location ?: c.profile.get().currentLocation
        val scale = readiness(energy, soreness)
        if (location != null && location != Location.BODYWEIGHT) c.profile.setLocation(location)
        c.workouts.startOneOff(name, loc, exercises, scale, energy, soreness)
        navigate("workout")
        return liveWorkout()
    }

    private suspend fun readiness(energy: Int?, soreness: Int?): com.swoll.app.domain.ReadinessScale {
        require((energy == null) == (soreness == null)) { "Give both energy and soreness, or neither" }
        require(energy == null || (energy in 1..5 && soreness!! in 1..5)) { "energy and soreness are 1 to 5" }
        if (energy == null || soreness == null) return com.swoll.app.domain.ReadinessScale.NORMAL
        val b = c.health.baseline()
        return com.swoll.app.domain.ReadinessEngine.assess(c.health.today(), b.restingHr, b.hrv, energy, soreness).scale
    }

    suspend fun logSet(sessionExerciseId: String, weight: Double, reps: Int, rpe: Int?, warmup: Boolean): JsonElement {
        val s = c.workouts.logSet(sessionExerciseId, unitToKg(weight, units()), reps, rpe, warmup)
        val done = c.workouts.live()?.takeIf { it.session.id == s.sessionId }?.readyToFinish == true
        return JsonPrimitive("Logged ${if (warmup) "warm-up" else "set ${s.setIndex + 1}"}: ${w(s.weightKg)} x ${s.reps}." +
            if (done) " That was the last set, so the app is finishing and saving the workout; don't call finish_workout." else "")
    }

    /** [rpe] 0 clears the rating; [warmup] moves the set between warm-up and working. */
    suspend fun editSet(setId: String, weight: Double?, reps: Int?, rpe: Int?, warmup: Boolean? = null): JsonElement {
        require(rpe == null || rpe in 0..10) { "rpe is 1 to 10, or 0 to clear it" }
        val s = c.workouts.editSet(setId, weight?.let { unitToKg(it, units()) }, reps, rpe?.takeIf { it > 0 }, warmup, clearRpe = rpe == 0)
        return JsonPrimitive("Set updated: ${if (s.isWarmup) "warm-up " else ""}${w(s.weightKg)} x ${s.reps}" + (s.rpe?.let { " @RPE $it" } ?: "") + ".")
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
            r.session.totalKcal?.let { put("estimated_kcal_burned", it.roundToInt()) }
            r.session.activeKcal?.let { put("estimated_active_kcal", it.roundToInt()) }
            putJsonArray("prs") { r.summary.prs.forEach { add("${it.exerciseName} ${it.kind.name.lowercase()} PR") } }
            put("saved_to_health_connect", r.savedToHealthConnect)
        }
    }

    /** One workout, live or finished, with the ids every workout edit needs. */
    suspend fun workout(sessionId: String): JsonElement {
        val s = c.db.sessions().byId(sessionId)?.takeIf { it.deletedAt == null } ?: error("No workout $sessionId. Use list_workouts.")
        val sets = c.db.sets().forSession(s.id)
        val lib = c.workouts.library()
        return buildJsonObject {
            put("session_id", s.id); put("name", s.name); put("date", workoutDate(s.startedAt))
            put("start_time", java.time.Instant.ofEpochMilli(s.startedAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0).toString())
            s.endedAt?.let { put("minutes", ((it - s.startedAt) / 60_000).toInt()) } ?: put("in_progress", true)
            put("location", s.location.name); put("notes", s.notes)
            s.activity?.let { put("class", it.name) }
            putJsonArray("exercises") {
                c.db.sessions().exercises(s.id).forEach { e ->
                    add(buildJsonObject {
                        put("session_exercise_id", e.id); put("exercise_id", e.exerciseId); put("name", lib[e.exerciseId]?.name ?: e.exerciseId)
                        put("target_sets", e.targetSets); put("reps", "${e.repLow}-${e.repHigh}")
                        e.targetWeightKg?.let { put("target_weight", w(it)) }
                        e.warmupSets?.takeIf { it.isNotEmpty() }?.let { put("warmup_sets", warmupJson(it)) }
                        putJsonArray("sets") {
                            sets.filter { it.sessionExerciseId == e.id }.forEach { st ->
                                add(buildJsonObject {
                                    put("set_id", st.id); put("weight", w(st.weightKg)); put("reps", st.reps)
                                    st.rpe?.let { put("rpe", it) }
                                    if (st.isWarmup) put("warmup", true)
                                })
                            }
                        }
                    })
                }
            }
        }
    }

    /** [date] is YYYY-MM-DD and [startTime] HH:MM, both local; either alone keeps the other. */
    suspend fun editWorkout(sessionId: String, name: String?, date: String?, startTime: String?, minutes: Int?, notes: String?, location: Location?): JsonElement {
        val s = c.db.sessions().byId(sessionId)?.takeIf { it.deletedAt == null } ?: error("No workout $sessionId. Use list_workouts.")
        val start = if (date == null && startTime == null) null else {
            val zone = java.time.ZoneId.systemDefault()
            val current = java.time.Instant.ofEpochMilli(s.startedAt).atZone(zone)
            val d = date?.let { requireNotNull(runCatching { java.time.LocalDate.parse(it) }.getOrNull()) { "date must be YYYY-MM-DD" } } ?: current.toLocalDate()
            val t = startTime?.let { requireNotNull(runCatching { java.time.LocalTime.parse(it) }.getOrNull()) { "start_time must be HH:MM" } } ?: current.toLocalTime()
            d.atTime(t).atZone(zone).toInstant().toEpochMilli()
        }
        val r = c.workouts.editSession(sessionId, name, start, minutes, notes, location)
        val hc = when (r.healthConnect) {
            true -> " Health Connect updated."
            false -> " Health Connect couldn't be updated; fix it there by hand."
            null -> ""
        }
        val e = r.session
        return JsonPrimitive("Saved \"${e.name}\" on ${workoutDate(e.startedAt)}" + (e.endedAt?.let { ", ${((it - e.startedAt) / 60_000).toInt()} min" } ?: "") + ".$hc")
    }

    suspend fun addWorkoutExercise(sessionId: String, exerciseId: String, sets: Int, repLow: Int, repHigh: Int, weight: Double?, warmups: List<WarmupInput>? = null): JsonElement {
        val e = c.workouts.addSessionExercise(sessionId, exerciseId, sets, repLow, repHigh, weight?.let { unitToKg(it, units()) }, warmupSets(warmups))
        return JsonPrimitive("Added ${exercise(e.exerciseId).name} (session_exercise_id ${e.id}). Log its sets with log_set.")
    }

    suspend fun editWorkoutExercise(
        sessionExerciseId: String, sets: Int?, repLow: Int?, repHigh: Int?, weight: Double?, warmups: List<WarmupInput>? = null, position: Int? = null,
    ): JsonElement {
        val e = c.workouts.editSessionExercise(sessionExerciseId, sets, repLow, repHigh, weight?.let { unitToKg(it, units()) }, warmupSets(warmups), position)
        val u = units()
        val unit = u.name.lowercase()
        val warm = e.warmupSets.orEmpty().takeIf { it.isNotEmpty() }?.let { ws -> " Warm-ups: " + ws.joinToString { "${r1(kgToUnit(it.weightKg, u))} $unit x ${it.reps}" } + "." } ?: " No warm-up sets."
        return JsonPrimitive("${exercise(e.exerciseId).name} now ${e.targetSets} x ${e.repLow}-${e.repHigh}" +
            (e.targetWeightKg?.let { " at ${w(it)} $unit" } ?: "") + (position?.let { ", exercise ${it + 1}" } ?: "") + "." + warm)
    }

    private suspend fun warmupSets(input: List<WarmupInput>?): List<com.swoll.app.domain.WarmupSet>? =
        input?.let { list -> val u = units(); list.map { com.swoll.app.domain.WarmupSet(unitToKg(it.weight, u), it.reps) } }

    private suspend fun warmupJson(sets: List<com.swoll.app.domain.WarmupSet>) = buildJsonArray {
        sets.forEach { add(buildJsonObject { put("weight", w(it.weightKg)); put("reps", it.reps) }) }
    }

    suspend fun removeWorkoutExercise(sessionExerciseId: String): JsonElement {
        val e = c.workouts.removeSessionExercise(sessionExerciseId)
        return JsonPrimitive("Removed ${exercise(e.exerciseId).name} and its sets from the workout.")
    }

    /** Confirm-card text for removing an exercise from a workout, read from the database. */
    suspend fun describeWorkoutExercise(sessionExerciseId: String?): String? {
        val e = sessionExerciseId?.let { c.db.sessions().sessionExercise(it) }?.takeIf { it.deletedAt == null } ?: return null
        val s = c.db.sessions().byId(e.sessionId) ?: return null
        val n = c.db.sets().forSession(s.id).count { it.sessionExerciseId == e.id }
        return "${exercise(e.exerciseId).name} and its $n logged set${if (n == 1) "" else "s"} from \"${s.name}\" (${workoutDate(s.startedAt)})"
    }

    suspend fun deleteSet(setId: String): JsonElement {
        val s = c.db.sets().byId(setId)?.takeIf { it.deletedAt == null } ?: error("No set $setId")
        c.workouts.deleteSet(setId)
        return JsonPrimitive("Deleted the ${w(s.weightKg)} x ${s.reps} set.")
    }

    suspend fun markWarmupDone(): JsonElement {
        c.workouts.active() ?: return JsonPrimitive("No workout in progress.")
        c.workouts.markWarmupDone()
        return JsonPrimitive("Warm-up marked done.")
    }

    suspend fun listWorkouts(limit: Int): JsonElement = buildJsonArray {
        c.workouts.recent(limit.coerceIn(1, 30)).forEach { item ->
            add(buildJsonObject {
                put("session_id", item.session.id); put("name", item.session.name)
                put("date", workoutDate(item.session.startedAt)); put("location", item.session.location.name)
                item.session.activity?.let { put("class", it.label) }
                item.session.endedAt?.let { put("minutes", ((it - item.session.startedAt) / 60_000).toInt()) }
                put("working_sets", item.workingSets); put("total_weight_lifted", w(item.volumeKg))
                item.session.totalKcal?.let { put("estimated_kcal_burned", it.roundToInt()) }
            })
        }
    }

    suspend fun logActivity(type: com.swoll.app.domain.ActivityType, minutes: Int, daysAgo: Int): JsonElement {
        val end = java.time.ZonedDateTime.now().minusDays(daysAgo.coerceIn(0, 30).toLong()).toInstant().toEpochMilli()
        val r = c.workouts.logActivity(type, minutes, end)
        return JsonPrimitive("Logged ${type.label}, $minutes min" + (if (r.savedToHealthConnect) ", saved to Health Connect." else "."))
    }

    suspend fun abandonWorkout(): JsonElement {
        val s = c.workouts.discard() ?: return JsonPrimitive("No workout in progress.")
        RestTimer.stop()
        navigate("today")
        return JsonPrimitive("Abandoned \"${s.name}\". Nothing from it was saved.")
    }

    suspend fun deleteWorkout(sessionId: String): JsonElement {
        val r = c.workouts.deleteWorkout(sessionId)
        val hc = when (r.healthConnect) {
            true -> " and from Health Connect"
            false -> ", but it couldn't be removed from Health Connect; delete it there by hand"
            null -> ""
        }
        return JsonPrimitive("Deleted \"${r.session.name}\" from ${workoutDate(r.session.startedAt)} from your history$hc.")
    }

    /** Confirm-card text for a workout, read from the database so the card can't show what the model made up. */
    suspend fun describeWorkout(sessionId: String?): String? {
        val s = sessionId?.let { c.db.sessions().byId(it) }?.takeIf { it.deletedAt == null && it.endedAt != null } ?: return null
        return "\"${s.name}\" from ${workoutDate(s.startedAt)}"
    }

    suspend fun liveWorkoutName(): String? = c.workouts.active()?.name

    private fun workoutDate(millis: Long): String =
        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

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

    private suspend fun checkDay(dayId: String?): String? {
        dayId ?: return null
        val days = c.programs.active()?.days.orEmpty()
        require(days.any { it.day.id == dayId }) { "No day $dayId in the active program. Use get_program." }
        return dayId
    }

    private suspend fun exercise(id: String) = requireNotNull(c.workouts.library()[id]) { "Unknown exercise_id \"$id\". Use search_exercises to find valid ids." }
}

/** A warm-up set from Coach, weight in the user's units. */
data class WarmupInput(val weight: Double, val reps: Int)

data class ProfileUpdate(
    val name: String? = null,
    val goals: String? = null,
    val daysPerWeek: Int? = null,
    val sessionMinutes: Int? = null,
    val injuries: String? = null,
    val units: Units? = null,
    val bodyWeight: Double? = null,
    /** YYYY-MM-DD. */
    val birthDate: String? = null,
    val sex: com.swoll.app.domain.Sex? = null,
    /** Inches when the units are lb, centimetres when kg. */
    val height: Double? = null,
    val homeEquipment: Set<Equipment>? = null,
    val gymEquipment: Set<Equipment>? = null,
    val markOnboarded: Boolean? = null,
    val experience: String? = null,
    val currentLocation: Location? = null,
    val gymWarmup: List<com.swoll.app.domain.WarmupDrill>? = null,
    val homeWarmup: List<com.swoll.app.domain.WarmupDrill>? = null,
    /** Field names to erase: birth_date, sex, height, body_weight, gym_warmup, home_warmup. */
    val clear: Set<String>? = null,
)

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

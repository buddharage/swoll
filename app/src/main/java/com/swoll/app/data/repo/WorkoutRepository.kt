package com.swoll.app.data.repo

import androidx.room.withTransaction
import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.db.ProgramSlotEntity
import com.swoll.app.data.db.ReadinessCheckInEntity
import com.swoll.app.data.db.SessionExerciseEntity
import com.swoll.app.data.db.SetLogEntity
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.db.WorkoutSessionEntity
import com.swoll.app.domain.CalorieEstimator
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.LoadType
import com.swoll.app.domain.Location
import com.swoll.app.domain.ProgressionEngine
import com.swoll.app.domain.ReadinessEngine
import com.swoll.app.domain.ReadinessScale
import com.swoll.app.domain.Recommendation
import com.swoll.app.domain.RestDefaults
import com.swoll.app.domain.SubstitutionEngine
import com.swoll.app.domain.TipBuilder
import com.swoll.app.domain.VolumeAnalyzer
import com.swoll.app.domain.WarmupSet
import com.swoll.app.domain.WarmupSetGenerator
import com.swoll.app.domain.WorkoutSummary
import com.swoll.app.domain.WorkoutSummaryBuilder
import com.swoll.app.health.HealthConnectManager
import com.swoll.app.health.WorkoutForHealth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class PlannedItem(
    val slot: ProgramSlotEntity?,
    val original: ExerciseEntity,
    val exercise: ExerciseEntity,
    /** False when nothing in the library fits this location; the original is kept. */
    val fits: Boolean,
    val sets: Int,
    val repLow: Int,
    val repHigh: Int,
    val recommendation: Recommendation,
) {
    val substituted: Boolean get() = original.id != exercise.id
}

data class TodayPlan(val day: ProgramDay?, val location: Location, val items: List<PlannedItem>)

data class LiveExercise(
    val entry: SessionExerciseEntity,
    val exercise: ExerciseEntity,
    val sets: List<SetLogEntity>,
    val lastTime: List<SetLogEntity>,
    val warmups: List<WarmupSet>,
    val restSeconds: Int,
) {
    val workingDone: Int get() = sets.count { !it.isWarmup }
    val complete: Boolean get() = workingDone >= entry.targetSets
}

/** [focusedId] is the exercise the user picked to do next; otherwise the first unfinished one is current. */
data class LiveSession(val session: WorkoutSessionEntity, val exercises: List<LiveExercise>, val focusedId: String? = null) {
    val current: LiveExercise? get() = exercises.firstOrNull { it.entry.id == focusedId && !it.complete } ?: exercises.firstOrNull { !it.complete }
}

data class FinishResult(val session: WorkoutSessionEntity, val summary: WorkoutSummary, val tip: String, val savedToHealthConnect: Boolean)

data class ActivityResult(val session: WorkoutSessionEntity, val savedToHealthConnect: Boolean)

data class WorkoutListItem(val session: WorkoutSessionEntity, val workingSets: Int, val volumeKg: Double)

/** [healthConnect] is null when the workout was never in Health Connect, false when removing it failed. */
data class DeleteResult(val session: WorkoutSessionEntity, val healthConnect: Boolean?)

data class SessionDetailExercise(val exercise: ExerciseEntity, val sets: List<SetLogEntity>)

/** A finished workout as the history screen shows it. PRs are judged against sessions before this one. */
data class SessionDetail(val session: WorkoutSessionEntity, val exercises: List<SessionDetailExercise>, val summary: WorkoutSummary, val tip: String)

data class CompressResult(val changes: List<String>, val estimatedMinutes: Int, val fits: Boolean)

/** Seconds of work per set used for time estimates, on top of the rest period. */
private const val WORK_SECONDS_PER_SET = 40

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutRepository(
    private val db: SwollDatabase,
    private val programs: ProgramRepository,
    private val profile: ProfileRepository,
    private val health: HealthRepository,
) {
    @Volatile private var libraryCache: Map<String, ExerciseEntity>? = null

    /** Held here, not in the screen, so Coach's idea of the current exercise matches what the user tapped. */
    private val focus = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun focus(sessionExerciseId: String?) { focus.value = sessionExerciseId }

    suspend fun library(): Map<String, ExerciseEntity> =
        libraryCache ?: db.exercises().all().associateBy { it.id }.also { if (it.isNotEmpty()) libraryCache = it }

    private suspend fun exercise(id: String) = requireNotNull(library()[id]) { "Unknown exercise id $id" }

    // ---------------------------------------------------------------- planning

    suspend fun plan(location: Location, dayId: String? = null): TodayPlan {
        val day = if (dayId != null) {
            programs.active()?.days?.firstOrNull { it.day.id == dayId } ?: error("No program day $dayId")
        } else {
            programs.nextDay()
        }
        val units = profile.get().units
        val equipment = profile.equipment(location)
        val lib = library()
        val withHistory = db.sets().exercisesWithHistory().toSet()
        val items = day?.slots.orEmpty().map { slot ->
            val original = exercise(slot.exerciseId)
            val resolved = SubstitutionEngine.resolve(original, equipment, lib.values.toList(), withHistory)
            val ex = resolved ?: original
            val (low, high) = repRangeFor(ex, slot)
            val rec = ProgressionEngine.recommend(ex, low, high, slot.sets, db.sets().lastSessionSets(ex.id), units, db.sets().historyForExercise(ex.id))
            PlannedItem(slot, original, ex, resolved != null, slot.sets, low, high, rec)
        }
        return TodayPlan(day, location, items)
    }

    /** Slot ranges suit the programmed lift; a swap to an unloaded variation uses that variation's own range. */
    private fun repRangeFor(ex: ExerciseEntity, slot: ProgramSlotEntity): Pair<Int, Int> =
        if (ex.id != slot.exerciseId && ex.loadType in setOf(LoadType.BODYWEIGHT, LoadType.BAND, LoadType.TIMED)) {
            ex.repRangeLow to ex.repRangeHigh
        } else slot.repLow to slot.repHigh

    // ---------------------------------------------------------------- session lifecycle

    suspend fun active(): WorkoutSessionEntity? = db.sessions().active()

    fun observeLive(): Flow<LiveSession?> = db.sessions().observeActive().flatMapLatest { s ->
        if (s == null) flowOf(null) else combine(db.sessions().observeExercises(s.id), db.sets().observeForSession(s.id), focus) { ex, sets, f -> Triple(ex, sets, f) }
            .mapLatest { (ex, sets, f) -> buildLive(s, ex, sets, f) }
    }

    suspend fun live(): LiveSession? {
        val s = db.sessions().active() ?: return null
        return buildLive(s, db.sessions().exercises(s.id), db.sets().forSession(s.id), focus.value)
    }

    private suspend fun buildLive(s: WorkoutSessionEntity, entries: List<SessionExerciseEntity>, sets: List<SetLogEntity>, focusedId: String?): LiveSession {
        val units = profile.get().units
        val bySe = sets.groupBy { it.sessionExerciseId }
        return LiveSession(s, entries.map { e ->
            val ex = exercise(e.exerciseId)
            LiveExercise(
                entry = e, exercise = ex,
                sets = bySe[e.id].orEmpty().sortedBy { it.completedAt },
                lastTime = db.sets().lastSessionSets(ex.id, excludeSessionId = s.id),
                warmups = WarmupSetGenerator.generate(ex, e.targetWeightKg ?: 0.0, units),
                restSeconds = RestDefaults.seconds(ex),
            )
        }, focusedId)
    }

    suspend fun start(location: Location, readiness: ReadinessScale, energy: Int?, soreness: Int?, dayId: String? = null): WorkoutSessionEntity {
        db.sessions().active()?.let { return it }
        focus.value = null
        val plan = plan(location, dayId)
        val units = profile.get().units
        val now = System.currentTimeMillis()
        val session = WorkoutSessionEntity(
            programDayId = plan.day?.day?.id, name = plan.day?.day?.name ?: "Workout", location = location,
            startedAt = now, readiness = readiness, energy = energy, soreness = soreness,
        )
        db.withTransaction {
            db.sessions().upsert(session)
            db.sessions().upsertExercises(plan.items.mapIndexed { i, item ->
                SessionExerciseEntity(
                    sessionId = session.id, position = i, slotId = item.slot?.id, exerciseId = item.exercise.id,
                    targetSets = ReadinessEngine.adjustSets(item.sets, readiness),
                    repLow = item.repLow, repHigh = item.repHigh,
                    targetWeightKg = ReadinessEngine.adjustWeightKg(item.recommendation.weightKg, readiness, item.exercise.loadType, units),
                )
            })
            if (energy != null && soreness != null) {
                db.recovery().upsertCheckIn(ReadinessCheckInEntity(epochDay = LocalDate.now().toEpochDay(), energy = energy, soreness = soreness, scale = readiness))
            }
        }
        return session
    }

    suspend fun markWarmupDone() {
        val s = db.sessions().active() ?: return
        db.sessions().upsert(s.copy(warmupDone = true, updatedAt = System.currentTimeMillis()))
    }

    suspend fun logSet(sessionExerciseId: String, weightKg: Double, reps: Int, rpe: Int?, isWarmup: Boolean): SetLogEntity {
        val se = requireNotNull(db.sessions().sessionExercise(sessionExerciseId)) { "No exercise $sessionExerciseId in this workout" }
        require(reps in 0..500) { "Reps must be between 0 and 500" }
        require(weightKg in 0.0..1000.0) { "Weight out of range" }
        require(rpe == null || rpe in 1..10) { "RPE must be 1 to 10" }
        val index = db.sets().forSession(se.sessionId).count { it.sessionExerciseId == se.id && it.isWarmup == isWarmup }
        val row = SetLogEntity(
            sessionId = se.sessionId, sessionExerciseId = se.id, exerciseId = se.exerciseId,
            setIndex = index, weightKg = weightKg, reps = reps, rpe = rpe, isWarmup = isWarmup,
        )
        db.sets().upsert(row)
        return row
    }

    /** Null arguments keep the set's value; [clearRpe] removes its rating. */
    suspend fun editSet(
        setId: String, weightKg: Double? = null, reps: Int? = null, rpe: Int? = null, isWarmup: Boolean? = null, clearRpe: Boolean = false,
    ): SetLogEntity {
        val s = requireNotNull(db.sets().byId(setId)) { "No set $setId" }
        val next = s.copy(
            weightKg = weightKg ?: s.weightKg, reps = reps ?: s.reps, rpe = if (clearRpe) null else rpe ?: s.rpe,
            isWarmup = isWarmup ?: s.isWarmup, updatedAt = System.currentTimeMillis(),
        )
        require(next.reps in 0..500 && next.weightKg in 0.0..1000.0) { "Value out of range" }
        db.sets().upsert(next)
        return next
    }

    suspend fun deleteSet(setId: String) {
        val s = db.sets().byId(setId) ?: return
        val now = System.currentTimeMillis()
        db.sets().upsert(s.copy(deletedAt = now, updatedAt = now))
    }

    /** Ranked swaps for an exercise in the live workout, using what's available at this location. */
    suspend fun alternatives(sessionExerciseId: String, jointFriendlyOnly: Boolean, unavailable: Set<Equipment>): List<ExerciseEntity> {
        val se = requireNotNull(db.sessions().sessionExercise(sessionExerciseId)) { "No exercise $sessionExerciseId in this workout" }
        val session = requireNotNull(db.sessions().byId(se.sessionId))
        val equipment = profile.equipment(session.location) - unavailable
        return SubstitutionEngine.alternatives(
            exercise(se.exerciseId), equipment, library().values.toList(),
            withHistory = db.sets().exercisesWithHistory().toSet(), jointFriendlyOnly = jointFriendlyOnly,
        )
    }

    /**
     * Swaps the exercise for the rest of this workout. Completed sets stay attached to the original
     * exercise (history is keyed by exercise id), and the remaining sets move to a new entry.
     */
    suspend fun swap(sessionExerciseId: String, newExerciseId: String): SessionExerciseEntity {
        val se = requireNotNull(db.sessions().sessionExercise(sessionExerciseId)) { "No exercise $sessionExerciseId in this workout" }
        val replacement = exercise(newExerciseId)
        val units = profile.get().units
        val done = db.sets().forSession(se.sessionId).count { it.sessionExerciseId == se.id && !it.isWarmup }
        val unloaded = replacement.loadType in setOf(LoadType.BODYWEIGHT, LoadType.BAND, LoadType.TIMED)
        val low = if (unloaded) replacement.repRangeLow else se.repLow
        val high = if (unloaded) replacement.repRangeHigh else se.repHigh
        val rec = ProgressionEngine.recommend(
            replacement, low, high, se.targetSets, db.sets().lastSessionSets(replacement.id, se.sessionId), units,
            db.sets().historyForExercise(replacement.id),
        )
        val now = System.currentTimeMillis()
        if (done == 0) {
            val updated = se.copy(exerciseId = replacement.id, repLow = low, repHigh = high, targetWeightKg = rec.weightKg, updatedAt = now)
            db.sessions().upsertExercises(listOf(updated))
            return updated
        }
        val remaining = (se.targetSets - done).coerceAtLeast(1)
        val inserted = SessionExerciseEntity(
            sessionId = se.sessionId, position = se.position + 1, slotId = se.slotId, exerciseId = replacement.id,
            targetSets = remaining, repLow = low, repHigh = high, targetWeightKg = rec.weightKg, updatedAt = now,
        )
        db.withTransaction {
            val later = db.sessions().exercises(se.sessionId).filter { it.position > se.position }
                .map { it.copy(position = it.position + 1, updatedAt = now) }
            db.sessions().upsertExercises(later + se.copy(targetSets = done, updatedAt = now) + inserted)
        }
        return inserted
    }

    /** Ends an exercise in the live workout at the sets already done; an untouched one is removed. */
    suspend fun skipRemaining(sessionExerciseId: String) {
        val se = requireNotNull(db.sessions().sessionExercise(sessionExerciseId)) { "No exercise $sessionExerciseId in this workout" }
        val sets = db.sets().forSession(se.sessionId).filter { it.sessionExerciseId == se.id }
        val done = sets.count { !it.isWarmup }
        val now = System.currentTimeMillis()
        val deleted = if (sets.isEmpty()) now else null
        db.sessions().upsertExercises(listOf(se.copy(targetSets = done, deletedAt = deleted, updatedAt = now)))
    }

    /** Trims the rest of the workout to fit [minutesLeft], dropping accessories first, never touching finished sets. */
    suspend fun compress(minutesLeft: Int): CompressResult {
        val live = requireNotNull(live()) { "No workout in progress" }
        val budget = minutesLeft * 60
        fun cost(e: LiveExercise, sets: Int) = sets * (e.restSeconds + WORK_SECONDS_PER_SET)
        val targets = live.exercises.associate { it.entry.id to it.entry.targetSets }.toMutableMap()
        fun remainingSeconds() = live.exercises.sumOf { e -> cost(e, (targets.getValue(e.entry.id) - e.workingDone).coerceAtLeast(0)) }
        val changes = mutableListOf<String>()

        if (remainingSeconds() > budget) {
            for (e in live.exercises.reversed()) {
                if (remainingSeconds() <= budget) break
                if (e.exercise.isCompound || e.complete) continue
                targets[e.entry.id] = e.workingDone
                changes += if (e.workingDone == 0) "Skip ${e.exercise.name}" else "Stop ${e.exercise.name} after ${e.workingDone} sets"
            }
        }
        var trimmed = true
        while (remainingSeconds() > budget && trimmed) {
            trimmed = false
            for (e in live.exercises.reversed()) {
                if (remainingSeconds() <= budget) break
                val t = targets.getValue(e.entry.id)
                if (e.exercise.isCompound && t - e.workingDone > 1) {
                    targets[e.entry.id] = t - 1
                    trimmed = true
                }
            }
        }
        live.exercises.filter { it.exercise.isCompound && targets.getValue(it.entry.id) < it.entry.targetSets }
            .forEach { changes += "${it.exercise.name}: ${it.entry.targetSets} -> ${targets.getValue(it.entry.id)} sets" }

        val now = System.currentTimeMillis()
        db.withTransaction {
            live.exercises.forEach { e ->
                val t = targets.getValue(e.entry.id)
                if (t != e.entry.targetSets) {
                    val deleted = if (t == 0 && e.workingDone == 0 && e.sets.isEmpty()) now else null
                    db.sessions().upsertExercises(listOf(e.entry.copy(targetSets = t, deletedAt = deleted, updatedAt = now)))
                }
            }
        }
        val estimate = (remainingSeconds() + 59) / 60
        return CompressResult(changes, estimate, remainingSeconds() <= budget)
    }

    /** Abandons the live workout: the session and everything logged in it are removed, so nothing counts. */
    suspend fun discard(): WorkoutSessionEntity? {
        val s = db.sessions().active() ?: return null
        tombstone(s)
        return s
    }

    /** Deletes a finished workout from history, progress and Health Connect. */
    suspend fun deleteWorkout(sessionId: String): DeleteResult {
        val s = db.sessions().byId(sessionId)?.takeIf { it.deletedAt == null } ?: error("No workout $sessionId")
        require(s.endedAt != null) { "That workout is still in progress; abandon it instead." }
        tombstone(s)
        val hc = if (s.healthConnectRecordId == null) null else runCatching { health.manager.deleteWorkout(s.id) }.getOrDefault(false)
        return DeleteResult(s, hc)
    }

    private suspend fun tombstone(s: WorkoutSessionEntity) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.sets().tombstoneForSession(s.id, now)
            db.sessions().tombstoneExercises(s.id, now)
            db.sessions().upsert(s.copy(deletedAt = now, updatedAt = now))
        }
    }

    /**
     * Logs a class that already happened as a finished session with no sets. It counts toward the streak and
     * workouts per week, and goes to Health Connect as its own exercise type.
     */
    suspend fun logActivity(type: com.swoll.app.domain.ActivityType, minutes: Int, endedAt: Long = System.currentTimeMillis()): ActivityResult {
        require(minutes in 5..600) { "Duration must be 5 to 600 minutes" }
        val p = profile.get()
        val start = endedAt - minutes * 60_000L
        val kcal = CalorieEstimator.estimate(
            minutes.toDouble(), health.currentWeightKg(p.bodyWeightKg), p.currentLocation, false,
            age = p.age, heightCm = p.heightCm, sex = p.sex, activity = type,
        )
        var s = WorkoutSessionEntity(
            programDayId = null, name = type.label, location = p.currentLocation, startedAt = start, endedAt = endedAt,
            activeKcal = kcal.activeKcal, totalKcal = kcal.totalKcal, activity = type,
        )
        db.sessions().upsert(s)
        val healthId = runCatching {
            health.manager.writeWorkout(
                WorkoutForHealth(s.id, "Swoll: ${type.label}", s.location, false, Instant.ofEpochMilli(start), Instant.ofEpochMilli(endedAt), kcal.activeKcal, kcal.totalKcal, type),
            )
        }.getOrNull()
        if (healthId != null) {
            s = s.copy(healthConnectRecordId = healthId, updatedAt = System.currentTimeMillis())
            db.sessions().upsert(s)
        }
        return ActivityResult(s, healthId != null)
    }

    suspend fun recent(limit: Int): List<WorkoutListItem> = db.sessions().finishedSince(0).take(limit).map { s ->
        val working = db.sets().forSession(s.id).filter { !it.isWarmup }
        WorkoutListItem(s, working.size, working.sumOf { it.weightKg * it.reps })
    }

    suspend fun detail(sessionId: String): SessionDetail? {
        val s = db.sessions().byId(sessionId)?.takeIf { it.deletedAt == null && it.endedAt != null } ?: return null
        val sets = db.sets().forSession(s.id)
        val lib = library()
        val ids = sets.map { it.exerciseId }.distinct()
        val earlier = ids.flatMap { db.sets().historyForExercise(it) }.filter { it.completedAt < s.startedAt }
        val minutes = ((s.endedAt ?: s.startedAt) - s.startedAt) / 60_000
        val summary = WorkoutSummaryBuilder.build(sets, earlier, lib, minutes)
        val entries = db.sessions().exercises(s.id)
        val bySe = sets.groupBy { it.sessionExerciseId }
        val fromEntries = entries.mapNotNull { e -> bySe[e.id]?.let { e.exerciseId to it } }
        // Sets whose entry is gone (e.g. synced without it) still show, grouped by exercise.
        val orphans = sets.filter { st -> entries.none { it.id == st.sessionExerciseId } }.groupBy { it.exerciseId }.toList()
        val exercises = (fromEntries + orphans).mapNotNull { (id, list) -> lib[id]?.let { SessionDetailExercise(it, list) } }
        val targets = entries.associate { it.exerciseId to (it.repLow..it.repHigh) }
        val tip = TipBuilder.tip(sets, lib, targets, VolumeAnalyzer.weekly(weekSets(), lib), profile.get().units)
        return SessionDetail(s, exercises, summary, tip)
    }

    suspend fun latestFinishedId(): String? = db.sessions().finishedSince(0).firstOrNull()?.id

    suspend fun finish(): FinishResult {
        val s = requireNotNull(db.sessions().active()) { "No workout in progress" }
        val sets = db.sets().forSession(s.id)
        require(sets.isNotEmpty() || s.warmupDone) { "Nothing has been logged in this workout yet. Abandon it instead so it doesn't count." }
        val p = profile.get()
        val end = System.currentTimeMillis()
        val warmupOnly = sets.none { !it.isWarmup } && s.warmupDone
        val minutes = ((end - s.startedAt) / 60_000.0)
        val kcal = CalorieEstimator.estimate(
            minutes, health.currentWeightKg(p.bodyWeightKg), s.location, warmupOnly,
            age = p.age, heightCm = p.heightCm, sex = p.sex,
        )
        var finished = s.copy(endedAt = end, activeKcal = kcal.activeKcal, totalKcal = kcal.totalKcal, updatedAt = end)
        db.sessions().upsert(finished)

        val healthId = runCatching {
            health.manager.writeWorkout(
                WorkoutForHealth(s.id, "Swoll: ${s.name}", s.location, warmupOnly, Instant.ofEpochMilli(s.startedAt), Instant.ofEpochMilli(end), kcal.activeKcal, kcal.totalKcal),
            )
        }.getOrNull()
        if (healthId != null) {
            finished = finished.copy(healthConnectRecordId = healthId, updatedAt = System.currentTimeMillis())
            db.sessions().upsert(finished)
        }

        val lib = library()
        val ids = sets.map { it.exerciseId }.distinct()
        val history = ids.flatMap { db.sets().historyForExercise(it) }
        val summary = WorkoutSummaryBuilder.build(sets, history, lib, minutes.toLong())
        val entries = db.sessions().exercises(s.id)
        val targets = entries.associate { it.exerciseId to (it.repLow..it.repHigh) }
        val tip = TipBuilder.tip(sets, lib, targets, VolumeAnalyzer.weekly(weekSets(), lib), p.units)
        return FinishResult(finished, summary, tip, healthId != null)
    }

    suspend fun weekSets(): List<SetLogEntity> {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return db.sets().finishedSince(monday.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }

    suspend fun sessionsSince(fromMillis: Long): List<WorkoutSessionEntity> = db.sessions().finishedSince(fromMillis)

    suspend fun history(exerciseId: String): List<SetLogEntity> = db.sets().historyForExercise(exerciseId)

    suspend fun setsSince(fromMillis: Long): List<SetLogEntity> = db.sets().finishedSince(fromMillis)
}

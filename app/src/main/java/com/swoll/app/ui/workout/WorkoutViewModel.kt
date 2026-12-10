package com.swoll.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.swoll.app.AppContainer
import com.swoll.app.data.repo.LiveExercise
import com.swoll.app.data.repo.LiveSession
import com.swoll.app.domain.SetPrefill
import com.swoll.app.domain.Units
import com.swoll.app.domain.WarmupDrill
import com.swoll.app.domain.WarmupRoutines
import com.swoll.app.timer.RestTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WorkoutViewModel(private val c: AppContainer) : ViewModel() {
    val live: StateFlow<LiveSession?> = c.workouts.observeLive().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val units: StateFlow<Units> = c.profile.observe().map { it.units }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Units.LB)
    val message = MutableStateFlow<String?>(null)
    val customWarmup = MutableStateFlow<String?>(null)

    fun select(id: String) = c.workouts.focus(id)

    suspend fun alternatives(e: LiveExercise, jointFriendly: Boolean, taken: Set<com.swoll.app.domain.Equipment>) =
        runCatching { c.workouts.alternatives(e.entry.id, jointFriendly, taken) }.getOrDefault(emptyList())

    fun swap(e: LiveExercise, exerciseId: String) = viewModelScope.launch {
        runCatching { c.workouts.swap(e.entry.id, exerciseId) }
            .onSuccess { c.workouts.focus(it.id); c.sync.syncIfSignedIn() }
            .onFailure { message.value = it.message }
    }

    fun skip(e: LiveExercise) = viewModelScope.launch {
        runCatching { c.workouts.skipRemaining(e.entry.id) }.onSuccess { c.sync.syncIfSignedIn() }.onFailure { message.value = it.message }
    }
    val hasCoach: Boolean get() = c.apiKeys.hasKey

    fun askCoachWarmup() = viewModelScope.launch {
        message.value = "Asking Coach..."
        customWarmup.value = c.coachExtras.warmup()
        message.value = if (customWarmup.value == null) "Coach couldn't answer; use the standard warm-up." else null
    }

    /** From the observed profile, so a warm-up Coach saves mid-workout shows straight away. */
    val warmupDrills: StateFlow<List<WarmupDrill>> =
        combine(live.filterNotNull().map { it.session.location }.distinctUntilChanged(), c.profile.observe()) { loc, p ->
            WarmupRoutines.forLocation(loc, p.gymWarmup, p.homeWarmup)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The profile's injuries and conditions text, for the warm-up's safety notes. */
    val healthNotes: StateFlow<String> = c.profile.observe().map { it.injuries }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun prefill(e: LiveExercise) = SetPrefill.next(
        e.entry.targetWeightKg, e.entry.repLow, e.entry.repHigh, e.sets, e.lastTime, e.warmups, e.setReps,
    )

    fun finishWarmup() = viewModelScope.launch { c.workouts.markWarmupDone(); c.sync.syncIfSignedIn() }

    fun logSet(e: LiveExercise, weightKg: Double, reps: Int, rpe: Int?, isWarmup: Boolean) = viewModelScope.launch {
        runCatching { c.workouts.logSet(e.entry.id, weightKg, reps, rpe, isWarmup) }
            .onSuccess {
                val workoutDone = c.workouts.live()?.exercises?.all { it.complete } == true
                if (SetPrefill.startsRestTimer(isWarmup, workoutDone)) RestTimer.start(c.context, e.exercise.name, e.restSeconds)
                // Pushed straight away so Claude or Gemini, through the MCP server, sees the set between sets.
                c.sync.syncIfSignedIn()
            }
            .onFailure { message.value = it.message }
    }

    fun editSet(id: String, weightKg: Double, reps: Int, rpe: Int?, isWarmup: Boolean) = viewModelScope.launch {
        runCatching { c.workouts.editSet(id, weightKg, reps, rpe, isWarmup, clearRpe = rpe == null) }.onSuccess { c.sync.syncIfSignedIn() }.onFailure { message.value = it.message }
    }

    fun deleteSet(id: String) = viewModelScope.launch { c.workouts.deleteSet(id); c.sync.syncIfSignedIn() }

    fun finish(onDone: () -> Unit) = viewModelScope.launch {
        runCatching { c.workouts.finish() }
            .onSuccess {
                c.lastFinish = it; RestTimer.stop(); onDone()
                c.sync.syncIfSignedIn()
            }
            .onFailure { message.value = it.message }
    }

    fun discard(onDone: () -> Unit) = viewModelScope.launch {
        c.workouts.discard(); RestTimer.stop(); onDone()
        c.sync.syncIfSignedIn()
    }
}

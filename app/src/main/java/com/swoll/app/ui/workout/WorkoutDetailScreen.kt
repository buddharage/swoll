package com.swoll.app.ui.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.swoll.app.AppContainer
import com.swoll.app.data.db.SetLogEntity
import com.swoll.app.data.repo.SessionDetail
import com.swoll.app.domain.Loading
import com.swoll.app.domain.PersonalRecord
import com.swoll.app.domain.Units
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class WorkoutDetailViewModel(val c: AppContainer) : ViewModel() {
    val detail = MutableStateFlow<SessionDetail?>(null)
    val loaded = MutableStateFlow(false)
    val units = MutableStateFlow(Units.LB)
    val message = MutableStateFlow<String?>(null)
    /** Profile stats the calorie estimate had to do without, e.g. ["height", "age"]. */
    val missingStats = MutableStateFlow<List<String>>(emptyList())
    private var id: String? = null

    /** Reads only: reload() also syncs, and a sync pull would trigger this again. */
    suspend fun show() { id?.let { detail.value = c.workouts.detail(it) } }

    /** Null [sessionId] means the workout just finished, or the latest one if the app restarted since. */
    fun load(sessionId: String?) = viewModelScope.launch {
        c.ready()
        val p = c.profile.get()
        units.value = p.units
        missingStats.value = missingForCalories(c.health.currentWeightKg(p.bodyWeightKg), p.heightCm, p.age, p.sex)
        val target = sessionId ?: c.lastFinish?.session?.id ?: c.workouts.latestFinishedId()
        id = target
        detail.value = target?.let { c.workouts.detail(it) }
        loaded.value = true
    }

    fun editSet(set: SetLogEntity, weightKg: Double, reps: Int, rpe: Int?, isWarmup: Boolean) = viewModelScope.launch {
        runCatching { c.workouts.editSet(set.id, weightKg, reps, rpe, isWarmup, clearRpe = rpe == null) }
            .onSuccess { message.value = null }
            .onFailure { message.value = it.message ?: "Couldn't save that set." }
        reload()
    }

    fun deleteSet(set: SetLogEntity) = viewModelScope.launch {
        c.workouts.deleteSet(set.id)
        reload()
    }

    private suspend fun reload() {
        detail.value = id?.let { c.workouts.detail(it) }
        c.sync.syncIfSignedIn()
    }
}

@Composable
fun WorkoutDetailScreen(sessionId: String?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel(key = "detail-$sessionId") { WorkoutDetailViewModel(it) }
    val d by vm.detail.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val units by vm.units.collectAsStateWithLifecycle()
    LaunchedEffect(sessionId) { vm.load(sessionId) }
    LaunchedEffect(sessionId) { vm.c.db.trainingChanges().collect { vm.show() } }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.swoll.app.SwollApp
    // Health Connect status and Coach's tip only exist for the workout just finished in this run of the app.
    val fresh = app.container.lastFinish?.takeIf { it.session.id == d?.session?.id }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val detail = d
        if (detail == null) {
            Text(if (loaded) "That workout isn't available." else "Loading...")
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
            return@Column
        }
        val s = detail.session
        Text(if (sessionId == null) "Workout complete" else s.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            java.time.Instant.ofEpochMilli(s.startedAt).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMM, h:mm a")) +
                (if (sessionId == null) " · ${s.name}" else "") + " · ${s.location.label}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val sum = detail.summary
        s.totalKcal?.let { total ->
            val missing by vm.missingStats.collectAsStateWithLifecycle()
            SectionCard("Estimated calories burned") {
                Text("~${total.roundToInt()} kcal", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                s.activeKcal?.let { Text("${it.roundToInt()} kcal from the workout itself, the rest is what your body burns at rest.", style = MaterialTheme.typography.bodySmall) }
                Text(
                    if (missing.isEmpty()) "Estimated from your weight, age, height and sex."
                    else "Add your ${missing.joinToString(", ")} in Settings > About you for a closer estimate.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SectionCard("Totals") {
            if (s.activity != null) {
                Text("Class · ${sum.durationMinutes} min")
            } else {
                Text("Total weight lifted: ${Loading.display(sum.totalVolumeKg, units)}")
                Text("Working sets: ${sum.workingSets}  ·  ${sum.durationMinutes} min")
            }
            fresh?.let {
                Text(if (it.savedToHealthConnect) "Saved to Health Connect." else "Not written to Health Connect (permission off).", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (s.activity == null) {
            SectionCard("Muscles trained") { Text(sum.musclesTrained.joinToString { it.label }.ifEmpty { "None logged" }) }
            SectionCard("Personal records") {
                if (sum.prs.isEmpty()) Text("No new PRs this time. Consistency is what builds them.")
                sum.prs.forEach { pr ->
                    val what = when (pr.kind) {
                        PersonalRecord.Kind.WEIGHT -> "heaviest: ${Loading.display(pr.weightKg, units)} x ${pr.reps}"
                        PersonalRecord.Kind.REPS -> "most reps: ${pr.reps}" + if (pr.weightKg > 0) " @ ${Loading.display(pr.weightKg, units)}" else ""
                    }
                    Text("${pr.exerciseName}: $what", fontWeight = FontWeight.Medium)
                }
            }
            // An old workout gets no tip: the rules read this week's volume, which says nothing about that day.
            if (fresh != null) {
                val coachTip by produceState<String?>(null) { value = app.container.coachExtras.tip() }
                SectionCard("Coach tip for next time") { Text(coachTip ?: fresh.tip) }
            } else if (sessionId == null) {
                SectionCard("Tip for next time") { Text(detail.tip) }
            }
            SetsCard(detail, units, vm)
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        // Clears the Coach button.
        androidx.compose.foundation.layout.Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun SetsCard(detail: SessionDetail, units: Units, vm: WorkoutDetailViewModel) {
    var editing by remember { mutableStateOf<Pair<SetLogEntity, com.swoll.app.domain.LoadType>?>(null) }
    val message by vm.message.collectAsStateWithLifecycle()
    SectionCard("Sets") {
        Text("Tap a set to fix it.", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        detail.exercises.forEach { ex ->
            val loaded = Loading.isLoaded(ex.exercise.loadType)
            Text(ex.exercise.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            ex.sets.forEach { set ->
                val load = if (loaded && set.weightKg > 0) "${Loading.display(set.weightKg, units)} x ${set.reps}" else "${set.reps}"
                Text(
                    (if (set.isWarmup) "Warm-up: " else "Set ${set.setIndex + 1}: ") + load + (set.rpe?.let { "  ·  RPE $it" } ?: ""),
                    modifier = Modifier.fillMaxWidth().clickable { editing = set to ex.exercise.loadType }.padding(vertical = 12.dp),
                )
            }
        }
    }
    editing?.let { (set, loadType) ->
        EditSetDialog(
            set, units, loadType, onDismiss = { editing = null },
            onSave = { kg, reps, rpe, warm -> vm.editSet(set, kg, reps, rpe, warm) },
            onDelete = { vm.deleteSet(set) },
        )
    }
}

/** What the calorie estimate falls back on: no weight means 75 kg; no height or age means no BMR; no sex means the midpoint. */
internal fun missingForCalories(weightKg: Double?, heightCm: Double?, age: Int?, sex: com.swoll.app.domain.Sex?): List<String> =
    listOfNotNull(
        "weight".takeIf { weightKg == null }, "height".takeIf { heightCm == null },
        "date of birth".takeIf { age == null }, "sex".takeIf { sex == null },
    )

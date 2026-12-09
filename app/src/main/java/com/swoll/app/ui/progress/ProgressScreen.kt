package com.swoll.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.columnSeries
import com.patrykandpatrick.vico.compose.cartesian.data.lineSeries
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.swoll.app.AppContainer
import com.swoll.app.data.db.ExerciseEntity
import com.swoll.app.data.repo.WorkoutListItem
import com.swoll.app.domain.Loading
import com.swoll.app.domain.MuscleVolume
import com.swoll.app.domain.Streak
import com.swoll.app.domain.Units
import com.swoll.app.domain.VolumeAnalyzer
import com.swoll.app.domain.kgToUnit
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ProgressState(
    val units: Units = Units.LB,
    val volume: List<MuscleVolume> = emptyList(),
    val streakWeeks: Int = 0,
    val workoutsLast8Weeks: List<Int> = emptyList(),
    val tracked: List<ExerciseEntity> = emptyList(),
    val selected: ExerciseEntity? = null,
    val strength: List<Double> = emptyList(),
    val bodyWeight: List<Double> = emptyList(),
    val recent: List<WorkoutListItem> = emptyList(),
    val message: String? = null,
)

class ProgressViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ProgressState())
    val state: StateFlow<ProgressState> = _state
    val workoutsChart = CartesianChartModelProducer()
    val strengthChart = CartesianChartModelProducer()
    val weightChart = CartesianChartModelProducer()

    fun load() = viewModelScope.launch {
        c.ready()
        val zone = ZoneId.systemDefault()
        val units = c.profile.get().units
        val lib = c.workouts.library()
        val today = LocalDate.now()
        val sessions = c.workouts.sessionsSince(0)
        val dates = sessions.map { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
        val perWeek = (7 downTo 0).map { w ->
            val start = today.minusWeeks(w.toLong()).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            dates.count { !it.isBefore(start) && it.isBefore(start.plusWeeks(1)) }
        }
        val tracked = c.db.sets().exercisesWithHistory().mapNotNull { lib[it] }.sortedBy { it.name }
        val weights = c.healthManager.runCatching { readWeightHistory(180) }.getOrDefault(emptyList()).map { kgToUnit(it.kg, units) }
        _state.update {
            it.copy(
                units = units, volume = VolumeAnalyzer.weekly(c.workouts.weekSets(), lib),
                streakWeeks = Streak.weeks(dates, today), workoutsLast8Weeks = perWeek,
                tracked = tracked, bodyWeight = weights, recent = c.workouts.recent(10),
            )
        }
        if (perWeek.any { it > 0 }) workoutsChart.runTransaction { columnSeries { series(perWeek) } }
        if (weights.size >= 2) weightChart.runTransaction { lineSeries { series(weights) } }
        (_state.value.selected ?: tracked.firstOrNull())?.let { select(it) }
    }

    fun delete(item: WorkoutListItem) = viewModelScope.launch {
        val msg = runCatching { c.workouts.deleteWorkout(item.session.id) }.fold(
            { r -> if (r.healthConnect == false) "Deleted. It couldn't be removed from Health Connect; delete it there by hand." else "Workout deleted." },
            { it.message ?: "Couldn't delete that workout." },
        )
        _state.update { it.copy(message = msg) }
        c.sync.syncIfSignedIn()
        load()
    }

    fun select(e: ExerciseEntity) = viewModelScope.launch {
        val units = _state.value.units
        val loaded = Loading.isLoaded(e.loadType)
        // One point per session: the heaviest working set, or the most reps for unloaded movements.
        val points = c.workouts.history(e.id).filter { !it.isWarmup }.groupBy { it.sessionId }.values
            .sortedBy { sets -> sets.minOf { it.completedAt } }
            .map { sets -> if (loaded) kgToUnit(sets.maxOf { it.weightKg }, units) else sets.maxOf { it.reps }.toDouble() }
        _state.update { it.copy(selected = e, strength = points) }
        if (points.size >= 2) strengthChart.runTransaction { lineSeries { series(points) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgressScreen(modifier: Modifier = Modifier) {
    val vm = appViewModel { ProgressViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.load() }
    val unit = if (s.units == Units.LB) "lb" else "kg"

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Progress", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        SectionCard("Recent workouts") {
            s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
            if (s.recent.isEmpty()) Text("Finished workouts show up here.")
            var deleting by remember { mutableStateOf<WorkoutListItem?>(null) }
            s.recent.forEach { item -> WorkoutRow(item, s.units, onDelete = { deleting = item }) }
            deleting?.let { item ->
                AlertDialog(
                    onDismissRequest = { deleting = null },
                    title = { Text("Delete this workout?") },
                    text = { Text("\"${item.session.name}\" from ${dateOf(item.session.startedAt)} is removed from your history, progress and Health Connect. This can't be undone.") },
                    confirmButton = { TextButton(onClick = { deleting = null; vm.delete(item) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
                )
            }
        }
        SectionCard("Streak") {
            Text("${s.streakWeeks} week${if (s.streakWeeks == 1) "" else "s"} in a row with at least one workout", style = MaterialTheme.typography.titleMedium)
            if (s.workoutsLast8Weeks.any { it > 0 }) {
                Text("Workouts per week, last 8 weeks", style = MaterialTheme.typography.labelMedium)
                CartesianChartHost(
                    rememberCartesianChart(rememberColumnCartesianLayer(), startAxis = VerticalAxis.rememberStart(), bottomAxis = HorizontalAxis.rememberBottom()),
                    vm.workoutsChart, Modifier.height(160.dp),
                )
            }
        }
        SectionCard("This week's sets per muscle") {
            Text("Green is on target (${VolumeAnalyzer.UNDER.toInt()}-${VolumeAnalyzer.OVER.toInt()} sets). Amber is under, red is over.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                s.volume.forEach { MuscleTile(it) }
            }
        }
        SectionCard("Strength") {
            if (s.tracked.isEmpty()) {
                Text("Log a workout to see your lifts trend here.")
            } else {
                var open by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { open = true }) { Text(s.selected?.name ?: "Pick an exercise") }
                    DropdownMenu(open, onDismissRequest = { open = false }) {
                        s.tracked.forEach { e -> DropdownMenuItem(text = { Text(e.name) }, onClick = { open = false; vm.select(e) }) }
                    }
                }
                val loaded = s.selected?.let { Loading.isLoaded(it.loadType) } == true
                Text(if (loaded) "Heaviest working set per session ($unit)" else "Most reps per session", style = MaterialTheme.typography.labelMedium)
                if (s.strength.size >= 2) {
                    CartesianChartHost(
                        rememberCartesianChart(rememberLineCartesianLayer(), startAxis = VerticalAxis.rememberStart(), bottomAxis = HorizontalAxis.rememberBottom()),
                        vm.strengthChart, Modifier.height(180.dp),
                    )
                } else Text("Needs at least two sessions of this exercise.")
            }
        }
        SectionCard("Body weight ($unit)") {
            if (s.bodyWeight.size >= 2) {
                CartesianChartHost(
                    rememberCartesianChart(rememberLineCartesianLayer(), startAxis = VerticalAxis.rememberStart(), bottomAxis = HorizontalAxis.rememberBottom()),
                    vm.weightChart, Modifier.height(180.dp),
                )
                Text("Latest: ${"%.1f".format(s.bodyWeight.last())} $unit", style = MaterialTheme.typography.bodySmall)
            } else Text("Log your weight in Health Connect (or a smart scale app) to see the trend.")
        }
        Spacer(Modifier.height(96.dp))
    }
}

private fun dateOf(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))

@Composable
private fun WorkoutRow(item: WorkoutListItem, units: Units, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.session.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val minutes = item.session.endedAt?.let { (it - item.session.startedAt) / 60_000 } ?: 0
            Text(
                if (item.session.activity != null) "${dateOf(item.session.startedAt)} · Class · $minutes min"
                else "${dateOf(item.session.startedAt)} · ${item.session.location.label} · ${item.workingSets} sets · ${Loading.display(item.volumeKg, units)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete ${item.session.name}", tint = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun MuscleTile(v: MuscleVolume) {
    val color = when (v.status) {
        MuscleVolume.Status.UNDER -> Color(0xFFFFB300)
        MuscleVolume.Status.OK -> Color(0xFF43A047)
        MuscleVolume.Status.OVER -> Color(0xFFE53935)
    }
    Column(
        Modifier.width(104.dp).background(color.copy(alpha = 0.25f), RoundedCornerShape(8.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(v.muscle.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        Text("%.1f".format(v.sets), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}

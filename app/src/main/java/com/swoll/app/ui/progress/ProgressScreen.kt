package com.swoll.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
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
    /** Points as (epochDay, value) for the selected exercise and metric. */
    val strength: List<Pair<Long, Double>> = emptyList(),
    val metric: StrengthMetric = StrengthMetric.TOP_SET,
    val showAll: Boolean = false,
    /** Weigh-ins as (epochDay, weight in the user's units). */
    val bodyWeight: List<Pair<Long, Double>> = emptyList(),
    val weightStatus: WeightStatus = WeightStatus.LOADING,
    val weightError: String? = null,
    val bmi: Double? = null,
    /** Newest Health Connect body fat as (epochDay, percent). */
    val bodyFat: Pair<Long, Double>? = null,
    val bodyFatAllowed: Boolean = false,
    val requestable: Set<String> = emptySet(),
    val recent: List<WorkoutListItem> = emptyList(),
    val message: String? = null,
    val strengthScore: com.swoll.app.data.repo.StrengthResult? = null,
    /** Overall strength score at the end of each of the last 12 weeks, as (epochDay, score); weeks with nothing scored are left out. */
    val strengthTrend: List<Pair<Long, Int>> = emptyList(),
)

enum class StrengthMetric(val label: String) { TOP_SET("Heaviest set"), E1RM("Estimated 1-rep max") }

/** Epley estimate; a single at RPE 10 is its own max. */
internal fun estimatedOneRepMax(weightKg: Double, reps: Int): Double = if (reps <= 1) weightKg else weightKg * (1 + reps / 30.0)

enum class WeightStatus { LOADING, OK, NO_HEALTH_CONNECT, NO_PERMISSION, NO_DATA, ERROR }

class ProgressViewModel(val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ProgressState())
    val state: StateFlow<ProgressState> = _state
    val workoutsChart = CartesianChartModelProducer()
    val strengthChart = CartesianChartModelProducer()
    val weightChart = CartesianChartModelProducer()
    val scoreChart = CartesianChartModelProducer()

    fun load() = viewModelScope.launch {
        c.ready()
        val zone = ZoneId.systemDefault()
        val profile = c.profile.get()
        val units = profile.units
        val lib = c.workouts.library()
        val today = LocalDate.now()
        val sessions = c.workouts.sessionsSince(0)
        val dates = sessions.map { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
        val perWeek = (7 downTo 0).map { w ->
            val start = today.minusWeeks(w.toLong()).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            dates.count { !it.isBefore(start) && it.isBefore(start.plusWeeks(1)) }
        }
        val tracked = c.db.sets().exercisesWithHistory().mapNotNull { lib[it] }.sortedBy { it.name }
        val hc = c.healthManager
        var weightError: String? = null
        val weightPermission = androidx.health.connect.client.permission.HealthPermission.getReadPermission(androidx.health.connect.client.records.WeightRecord::class)
        val weights: List<Pair<Long, Double>> = when {
            !hc.available -> emptyList()
            weightPermission !in hc.grantedPermissions() -> emptyList()
            else -> runCatching { hc.readWeightHistory(365) }.onFailure { weightError = it.message ?: it.javaClass.simpleName }.getOrDefault(emptyList())
                .map { it.time.atZone(zone).toLocalDate().toEpochDay() to kgToUnit(it.kg, units) }
                // One point per day (the last weigh-in) so the line isn't jagged from repeat readings.
                .groupBy { it.first }.map { (_, v) -> v.last() }
        }
        val weightStatus = when {
            !hc.available -> WeightStatus.NO_HEALTH_CONNECT
            weightError != null -> WeightStatus.ERROR
            weightPermission !in hc.grantedPermissions() -> WeightStatus.NO_PERMISSION
            weights.isEmpty() -> WeightStatus.NO_DATA
            else -> WeightStatus.OK
        }
        val bodyFatPermission = androidx.health.connect.client.permission.HealthPermission.getReadPermission(androidx.health.connect.client.records.BodyFatRecord::class)
        val bodyFatAllowed = hc.available && bodyFatPermission in hc.grantedPermissions()
        val bodyFat = runCatching { hc.latestBodyFat() }.getOrNull()?.let { (t, pct) -> t.atZone(zone).toLocalDate().toEpochDay() to pct }
        val bmi = com.swoll.app.domain.Bmi.of(c.health.currentWeightKg(profile.bodyWeightKg), profile.heightCm)
        val recent = c.workouts.recent(if (_state.value.showAll) Int.MAX_VALUE else RECENT)
        val strengthNow = c.workouts.strength()
        val trend = if (strengthNow.report == null) emptyList() else (11 downTo 0).mapNotNull { w ->
            val end = today.minusWeeks(w.toLong())
            val at = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
            c.workouts.strength(at).report?.let { end.toEpochDay() to it.overall }
        }
        _state.update {
            it.copy(
                units = units, volume = VolumeAnalyzer.weekly(c.workouts.weekSets(), lib),
                streakWeeks = Streak.weeks(dates, today), workoutsLast8Weeks = perWeek,
                tracked = tracked, bodyWeight = weights, recent = recent,
                weightStatus = weightStatus, weightError = weightError,
                bmi = bmi, bodyFat = bodyFat, bodyFatAllowed = bodyFatAllowed,
                requestable = runCatching { hc.requestablePermissions() }.getOrDefault(emptySet()),
                strengthScore = strengthNow, strengthTrend = trend,
            )
        }
        if (trend.size >= 2) scoreChart.runTransaction { lineSeries { series(trend.map { it.first }, trend.map { it.second }) } }
        if (perWeek.any { it > 0 }) workoutsChart.runTransaction { columnSeries { series(perWeek) } }
        if (weights.size >= 2) weightChart.runTransaction { lineSeries { series(weights.map { it.first }, weights.map { it.second }) } }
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

    fun showAll() = viewModelScope.launch {
        _state.update { it.copy(showAll = true, recent = c.workouts.recent(Int.MAX_VALUE)) }
    }

    fun setMetric(m: StrengthMetric) {
        _state.update { it.copy(metric = m) }
        _state.value.selected?.let { select(it) }
    }

    fun select(e: ExerciseEntity) = viewModelScope.launch {
        val units = _state.value.units
        val loaded = Loading.isLoaded(e.loadType)
        val metric = _state.value.metric
        val zone = ZoneId.systemDefault()
        // One point per day, placed on its date so gaps between sessions show.
        val points = c.workouts.history(e.id).filter { !it.isWarmup }
            .groupBy { Instant.ofEpochMilli(it.completedAt).atZone(zone).toLocalDate().toEpochDay() }
            .toSortedMap()
            .map { (day, sets) ->
                day to when {
                    !loaded -> sets.maxOf { it.reps }.toDouble()
                    metric == StrengthMetric.E1RM -> kgToUnit(sets.maxOf { estimatedOneRepMax(it.weightKg, it.reps) }, units)
                    else -> kgToUnit(sets.maxOf { it.weightKg }, units)
                }
            }
        _state.update { it.copy(selected = e, strength = points) }
        if (points.size >= 2) strengthChart.runTransaction { lineSeries { series(points.map { it.first }, points.map { it.second }) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgressScreen(onOpenWorkout: (String) -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { ProgressViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(Unit) { vm.c.db.trainingChanges().collect { vm.load() } }
    val permissions = androidx.activity.compose.rememberLauncherForActivityResult(com.swoll.app.health.HealthConnectManager.requestContract()) { vm.load() }
    val unit = if (s.units == Units.LB) "lb" else "kg"

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.swoll.app.ui.common.ScreenTitle("Progress")
        StrengthScoreCard(s, vm)
        BodyWeightCard(s, unit, vm, onGrant = { permissions.launch(s.requestable) })
        SectionCard("Recent workouts") {
            s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
            if (s.recent.isEmpty()) Text("Finished workouts show up here.")
            var deleting by remember { mutableStateOf<WorkoutListItem?>(null) }
            s.recent.forEach { item -> WorkoutRow(item, s.units, onOpen = { onOpenWorkout(item.session.id) }, onDelete = { deleting = item }) }
            if (!s.showAll && s.recent.size >= RECENT) TextButton(onClick = vm::showAll) { Text("Show all workouts") }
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
                    // Column i is the week starting (7 - i) Mondays ago; workouts are whole numbers.
                    rememberCartesianChart(
                        rememberColumnCartesianLayer(),
                        startAxis = VerticalAxis.rememberStart(itemPlacer = remember { VerticalAxis.ItemPlacer.step({ 1.0 }) }),
                        bottomAxis = HorizontalAxis.rememberBottom(valueFormatter = remember {
                            val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
                            val monday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                            CartesianValueFormatter { _, x, _ -> monday.minusWeeks(7 - x.toLong()).format(fmt) }
                        }),
                    ),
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
                if (loaded) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        StrengthMetric.entries.forEachIndexed { i, m ->
                            SegmentedButton(
                                s.metric == m, { vm.setMetric(m) }, SegmentedButtonDefaults.itemShape(i, StrengthMetric.entries.size),
                            ) { Text(m.label, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
                Text(
                    when {
                        !loaded -> "Most reps per day"
                        s.metric == StrengthMetric.E1RM -> "Best estimated 1-rep max per day ($unit), from weight and reps"
                        else -> "Heaviest working set per day ($unit)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
                if (s.strength.size >= 2) {
                    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
                    val dates = CartesianValueFormatter { _, x, _ -> LocalDate.ofEpochDay(x.toLong()).format(fmt) }
                    CartesianChartHost(
                        rememberCartesianChart(rememberLineCartesianLayer(), startAxis = VerticalAxis.rememberStart(), bottomAxis = HorizontalAxis.rememberBottom(valueFormatter = dates)),
                        vm.strengthChart, Modifier.height(180.dp),
                    )
                } else Text("Needs at least two sessions of this exercise.")
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun StrengthScoreCard(s: ProgressState, vm: ProgressViewModel) {
    val result = s.strengthScore ?: return
    SectionCard("Strength score") {
        val report = result.report
        when {
            result.missing.isNotEmpty() -> Text("Add your ${result.missing.joinToString(" and ")} in Settings > About you to see how your lifts compare.")
            report == null -> Text("Log one of the main lifts (presses, rows, pulldowns, squats, deadlifts, hip thrusts, leg press) to get a score.")
            else -> {
                Text("${report.overall}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("${report.level.label} · out of 100, against lifters of your sex and body weight", style = MaterialTheme.typography.bodySmall)
                report.muscles.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(m.muscle.label, Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.LinearProgressIndicator(progress = { m.score / 100f }, modifier = Modifier.weight(1f).height(8.dp))
                        Text("${m.score}", Modifier.width(32.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text("Each muscle scores its best lift from the last 90 days. Standards: Strength Level (strengthlevel.com) community data; not adjusted for age.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.strengthTrend.size >= 2) {
                    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
                    val dates = CartesianValueFormatter { _, x, _ -> LocalDate.ofEpochDay(x.toLong()).format(fmt) }
                    Text("Score at the end of each week", style = MaterialTheme.typography.labelMedium)
                    CartesianChartHost(
                        rememberCartesianChart(rememberLineCartesianLayer(), startAxis = VerticalAxis.rememberStart(), bottomAxis = HorizontalAxis.rememberBottom(valueFormatter = dates)),
                        vm.scoreChart, Modifier.height(160.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BodyWeightCard(s: ProgressState, unit: String, vm: ProgressViewModel, onGrant: () -> Unit) {
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    SectionCard("Body weight ($unit)") {
        when (s.weightStatus) {
            WeightStatus.LOADING -> Text("Loading...")
            WeightStatus.NO_HEALTH_CONNECT -> Text("Health Connect isn't available on this phone, so Swoll can't read your weigh-ins.")
            WeightStatus.NO_PERMISSION -> {
                Text("Swoll doesn't have permission to read your weight from Health Connect.")
                OutlinedButton(onClick = onGrant) { Text("Allow weight access") }
            }
            WeightStatus.NO_DATA -> Text(
                "Health Connect has no weigh-ins from the last year. Google Health and other apps only show up here if they share weight with Health Connect: " +
                    "open the Health Connect app > App permissions, pick the app with your weight, and allow it to write Weight. " +
                    "You can check what's there under Health Connect > Data and access > Body measurements > Weight.",
            )
            WeightStatus.ERROR -> Text("Couldn't read weight from Health Connect: ${s.weightError}", color = MaterialTheme.colorScheme.error)
            WeightStatus.OK -> {
                val (lastDay, last) = s.bodyWeight.last()
                Text("${"%.1f".format(last)} $unit", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                val first = s.bodyWeight.first()
                val change = last - first.second
                Text(
                    "Latest ${java.time.LocalDate.ofEpochDay(lastDay).format(fmt)}" +
                        if (s.bodyWeight.size >= 2) " · ${if (change >= 0) "+" else ""}${"%.1f".format(change)} $unit since ${java.time.LocalDate.ofEpochDay(first.first).format(fmt)}" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (s.bodyWeight.size >= 2) {
                    val dates = CartesianValueFormatter { _, x, _ -> java.time.LocalDate.ofEpochDay(x.toLong()).format(fmt) }
                    CartesianChartHost(
                        rememberCartesianChart(
                            rememberLineCartesianLayer(),
                            startAxis = VerticalAxis.rememberStart(),
                            bottomAxis = HorizontalAxis.rememberBottom(valueFormatter = dates),
                        ),
                        vm.weightChart, Modifier.height(200.dp),
                    )
                } else Text("One more weigh-in and you'll see a trend line.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column {
                Text("BMI", style = MaterialTheme.typography.labelLarge)
                Text(s.bmi?.let { "%.1f".format(it) } ?: "Add height in Settings", fontWeight = FontWeight.Bold)
            }
            Column {
                Text("Body fat", style = MaterialTheme.typography.labelLarge)
                val fat = s.bodyFat
                when {
                    fat != null -> Text("${"%.1f".format(fat.second)}% · ${java.time.LocalDate.ofEpochDay(fat.first).format(fmt)}", fontWeight = FontWeight.Bold)
                    s.bodyFatAllowed -> Text("No readings yet", style = MaterialTheme.typography.bodySmall)
                    s.weightStatus != WeightStatus.NO_HEALTH_CONNECT -> TextButton(onClick = onGrant) { Text("Allow body fat access") }
                }
            }
        }
    }
}

private const val RECENT = 10

private fun dateOf(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))

@Composable
private fun WorkoutRow(item: WorkoutListItem, units: Units, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open ${item.session.name}", onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.session.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val minutes = item.session.endedAt?.let { (it - item.session.startedAt) / 60_000 } ?: 0
            val kcal = item.session.totalKcal?.let { " · ~${it.toInt()} kcal" } ?: ""
            Text(
                if (item.session.activity != null) "${dateOf(item.session.startedAt)} · Class · $minutes min$kcal"
                else "${dateOf(item.session.startedAt)} · ${item.session.location.label} · ${item.workingSets} set${if (item.workingSets == 1) "" else "s"} · ${Loading.display(item.volumeKg, units)}$kcal",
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
    val shape = RoundedCornerShape(8.dp)
    // The outline keeps the status readable on the dark theme, where the tint alone is faint.
    Column(
        Modifier.width(104.dp).background(color.copy(alpha = 0.25f), shape).border(1.dp, color, shape).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(v.muscle.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        Text("%.1f".format(v.sets), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}

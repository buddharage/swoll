package com.swoll.app.ui.today

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.swoll.app.AppContainer
import com.swoll.app.data.repo.TodayPlan
import com.swoll.app.domain.Loading
import com.swoll.app.domain.Location
import com.swoll.app.domain.ReadinessEngine
import com.swoll.app.domain.ReadinessResult
import com.swoll.app.domain.Units
import com.swoll.app.health.HealthConnectManager
import com.swoll.app.health.RecoverySnapshot
import com.swoll.app.ui.common.AccentCard
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.patternColor
import com.swoll.app.ui.theme.HeroBrush
import com.swoll.app.ui.theme.HeroStart
import com.swoll.app.ui.common.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayState(
    val loading: Boolean = true,
    val location: Location = Location.GYM,
    val units: Units = Units.LB,
    val plan: TodayPlan? = null,
    val programName: String? = null,
    val days: List<com.swoll.app.data.repo.ProgramDay> = emptyList(),
    /** The day the rotation would pick; the user can choose another. */
    val nextDayId: String? = null,
    val selectedDayId: String? = null,
    val recovery: RecoverySnapshot = RecoverySnapshot(),
    /** Estimated per-muscle recovery from recent lifting, least recovered first. */
    val muscleRecovery: List<com.swoll.app.domain.MuscleFreshness> = emptyList(),
    val healthConnected: Boolean = false,
    val healthAvailable: Boolean = false,
    val workoutInProgress: Boolean = false,
    val requestPermissions: Set<String> = emptySet(),
    val onboarded: Boolean = true,
    val error: String? = null,
    val notice: String? = null,
)

class TodayViewModel(val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(TodayState())
    val state: StateFlow<TodayState> = _state

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        c.ready()
        runCatching {
            // The Bodyweight tab is gone; no-equipment workouts are started through Coach.
            if (c.profile.get().currentLocation == Location.BODYWEIGHT) c.profile.setLocation(Location.HOME)
            val p = c.profile.get()
            val connected = c.healthManager.available && c.healthManager.connected()
            val recovery = if (connected) c.health.refreshToday() else c.health.today()
            val program = c.programs.active()
            val next = c.programs.nextDay()?.day?.id
            val chosen = _state.value.selectedDayId?.takeIf { id -> program?.days?.any { it.day.id == id } == true }
            val fresh = TodayState(
                loading = false, location = p.currentLocation, units = p.units,
                plan = c.workouts.plan(p.currentLocation, chosen), recovery = recovery, muscleRecovery = c.workouts.muscleRecovery(),
                programName = program?.program?.name, days = program?.days.orEmpty(), nextDayId = next, selectedDayId = chosen,
                healthConnected = connected, healthAvailable = c.healthManager.available,
                workoutInProgress = c.workouts.active() != null, onboarded = p.onboarded,
                requestPermissions = c.healthManager.requestablePermissions(),
            )
            // Keeps a "class logged" notice that was set while this reload was reading.
            _state.update { fresh.copy(notice = it.notice) }
        }.onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    fun setLocation(location: Location) = viewModelScope.launch {
        c.profile.setLocation(location)
        _state.update { it.copy(location = location, plan = c.workouts.plan(location, it.selectedDayId)) }
    }

    fun selectDay(dayId: String) = viewModelScope.launch {
        val chosen = dayId.takeIf { it != _state.value.nextDayId }
        _state.update { it.copy(selectedDayId = chosen, plan = c.workouts.plan(it.location, chosen)) }
    }

    fun logActivity(type: com.swoll.app.domain.ActivityType, minutes: Int, daysAgo: Int) = viewModelScope.launch {
        val end = java.time.ZonedDateTime.now().minusDays(daysAgo.toLong()).toInstant().toEpochMilli()
        val notice = runCatching { c.workouts.logActivity(type, minutes, end) }.fold(
            { "Logged ${type.label}, $minutes min" + if (it.savedToHealthConnect) " (saved to Health Connect)." else "." },
            { it.message ?: "Couldn't log that class." },
        )
        _state.update { it.copy(notice = notice) }
        c.sync.syncIfSignedIn()
    }

    suspend fun assess(energy: Int, soreness: Int): ReadinessResult {
        val b = c.health.baseline()
        return ReadinessEngine.assess(_state.value.recovery, b.restingHr, b.hrv, energy, soreness)
    }

    suspend fun start(result: ReadinessResult, energy: Int, soreness: Int) {
        c.workouts.start(_state.value.location, result.scale, energy, soreness, _state.value.selectedDayId)
        _state.update { it.copy(selectedDayId = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(onOpenWorkout: () -> Unit, onOpenOnboarding: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { TodayViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    var checkIn by remember { mutableStateOf(false) }
    var logClass by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(HealthConnectManager.requestContract()) { vm.refresh() }

    LaunchedEffect(Unit) { vm.refresh() }
    // Coach and sync pulls change the program, profile and workouts while this screen is open.
    LaunchedEffect(Unit) { vm.c.db.trainingChanges().collect { vm.refresh() } }

    LazyColumn(
        modifier.padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            val tabs = listOf(Location.GYM, Location.HOME)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, loc ->
                    SegmentedButton(
                        selected = s.location == loc, onClick = { vm.setLocation(loc) },
                        shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                    ) { Text(loc.label) }
                }
            }
        }
        s.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        if (s.days.size > 1 && !s.workoutInProgress) item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.programName ?: "Program", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.days.forEach { d ->
                        val selected = (s.selectedDayId ?: s.nextDayId) == d.day.id
                        androidx.compose.material3.FilterChip(
                            selected = selected, onClick = { vm.selectDay(d.day.id) },
                            label = { Text(d.day.name + if (d.day.id == s.nextDayId) " · up next" else "") },
                        )
                    }
                }
            }
        }
        s.plan?.let { plan ->
            item {
                HeroCard(
                    title = plan.day?.day?.name ?: "No program",
                    subtitle = plan.day?.day?.focus?.takeIf { it.isNotBlank() },
                    detail = "${plan.items.size} exercises · ${plan.items.sumOf { it.sets }} sets · ${s.location.label}",
                    button = (if (s.workoutInProgress) "Resume workout" else "Start workout").takeUnless { checkIn },
                    enabled = plan.items.isNotEmpty() || s.workoutInProgress,
                    onClick = { if (s.workoutInProgress) onOpenWorkout() else checkIn = true },
                )
            }
            val trained = plan.items.flatMap { it.exercise.primaryMuscles }.toSet()
            val recovering = s.muscleRecovery.filter { it.muscle in trained && it.percent < 100 }
            if (recovering.isNotEmpty() && !s.workoutInProgress) item {
                Text(
                    "Still recovering (estimate): " + recovering.joinToString { "${it.muscle.label} ${it.percent}%" },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Below the workout card, so Start workout is on screen at launch.
        if (!s.onboarded) item {
            SectionCard("Meet your coach") {
                Text("Chat with Coach to set your goals, schedule, equipment and any injuries. Until then you're on a beginner full-body plan.")
                Button(onClick = onOpenOnboarding) { Text("Start onboarding chat") }
            }
        }
        item { RecoveryCard(s, onConnect = { permissions.launch(s.requestPermissions) }) }
        s.plan?.let { plan ->
            items(plan.items, key = { it.slot?.id ?: it.exercise.id }) { item ->
                AccentCard(patternColor(item.exercise.pattern), Modifier.animateItem()) {
                    Text(item.exercise.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val target = if (Loading.isLoaded(item.exercise.loadType) && item.recommendation.weightKg > 0) {
                        "  @ ${Loading.display(item.recommendation.weightKg, s.units)}"
                    } else ""
                    val unit = if (item.exercise.loadType == com.swoll.app.domain.LoadType.TIMED) "s" else " reps"
                    val reps = item.recommendation.setReps.takeIf { it.isNotEmpty() }?.let { r -> if (r.distinct().size == 1) "${r.first()}$unit" else "${r.joinToString(", ")}$unit" }
                        ?: "${item.repLow}-${item.repHigh}$unit"
                    Text("${item.sets} sets × $reps$target", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.recommendation.deload) Text(item.recommendation.reason, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                    if (item.substituted) Text("Swapped from ${item.original.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    if (!item.fits) Text("Nothing in the library fits this location; ask Coach for an alternative.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item {
            OutlinedButton(onClick = { logClass = true }, modifier = Modifier.fillMaxWidth()) { Text("Log a class (yoga, cycling...)") }
            s.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp)) }
        }
    }

    if (logClass) {
        ModalBottomSheet(onDismissRequest = { logClass = false }) {
            LogClassSheet(onSave = { type, minutes, daysAgo -> logClass = false; vm.logActivity(type, minutes, daysAgo) })
        }
    }
    if (checkIn) {
        ModalBottomSheet(onDismissRequest = { checkIn = false }) {
            ReadinessCheckInSheet(vm, onStarted = { checkIn = false; vm.refresh(); onOpenWorkout() })
        }
    }
}

@Composable
private fun HeroCard(title: String, subtitle: String?, detail: String, button: String?, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().background(HeroBrush).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Today", style = MaterialTheme.typography.labelLarge, color = Color.White)
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White) }
            Text(detail, style = MaterialTheme.typography.labelLarge, color = Color.White)
            // Hidden while the check-in sheet is open, so there's only one Start button on screen.
            if (button != null) {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = onClick, enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = HeroStart),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(button, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun RecoveryCard(s: TodayState, onConnect: () -> Unit) {
    SectionCard("Recovery") {
        val r = s.recovery
        if (!s.healthAvailable) {
            Text("Health Connect isn't available on this device.")
        } else if (!s.healthConnected) {
            Text("Connect Health Connect so Coach can factor in your sleep and heart rate.")
            OutlinedButton(onClick = onConnect) { Text("Connect Health Connect") }
        } else {
            // Only metrics with data get a tile; a row of "--" told the user nothing.
            val metrics = listOfNotNull(
                r.sleepMinutes?.let { "Sleep" to "${it / 60}h ${it % 60}m" },
                r.restingHeartRate?.let { "Resting HR" to "${it.toInt()} bpm" },
                r.hrvRmssdMs?.let { "HRV" to "${it.toInt()} ms" },
                r.steps?.let { "Steps" to it.toString() },
            )
            if (metrics.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                metrics.forEach { (label, value) -> Metric(label, value) }
            }
            if (r.sleepMinutes == null && r.restingHeartRate == null && r.hrvRmssdMs == null) {
                Text("No sleep or heart data yet today. Wear your watch to bed to get readiness insights.")
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReadinessCheckInSheet(vm: TodayViewModel, onStarted: () -> Unit) {
    var energy by remember { mutableIntStateOf(3) }
    var soreness by remember { mutableIntStateOf(2) }
    var result by remember { mutableStateOf<ReadinessResult?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Quick check-in", style = MaterialTheme.typography.titleLarge)
        ScaleRow("Energy", listOf("Drained", "Low", "OK", "Good", "Great"), energy) { energy = it; result = null }
        ScaleRow("Muscle soreness", listOf("None", "Mild", "Some", "Quite", "Very"), soreness) { soreness = it; result = null }
        // Keeps the last result so the card still has text while it collapses.
        val shown = remember { mutableStateOf<ReadinessResult?>(null) }.apply { if (result != null) value = result }.value
        AnimatedVisibility(visible = result != null) {
            shown?.let { r ->
                SectionCard("Today's plan") {
                    Text("Lighter today: ${r.scale.label.replaceFirstChar { it.lowercase() }}.", fontWeight = FontWeight.SemiBold)
                    if (r.reasons.isNotEmpty()) Text("Because of ${r.reasons.joinToString()}.")
                }
            }
        }
        Button(
            onClick = {
                scope.launch {
                    val r = result
                    if (r == null) {
                        val assessed = vm.assess(energy, soreness)
                        // A full workout needs no explanation, so go straight in; a lighter one stops to say why.
                        if (assessed.scale == com.swoll.app.domain.ReadinessScale.NORMAL) {
                            vm.start(assessed, energy, soreness)
                            onStarted()
                        } else {
                            result = assessed
                        }
                    } else {
                        vm.start(r, energy, soreness)
                        onStarted()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (result == null) "Check in and start" else "Start lighter workout") }
    }
}

@Composable
private fun ScaleRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, text ->
            SegmentedButton(
                selected = selected == i + 1, onClick = { onSelect(i + 1) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                // No check mark: five labels need the full width of each segment.
                icon = {},
            ) { Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LogClassSheet(onSave: (com.swoll.app.domain.ActivityType, Int, Int) -> Unit) {
    var type by remember { mutableStateOf<com.swoll.app.domain.ActivityType?>(null) }
    var minutes by remember { mutableIntStateOf(60) }
    var daysAgo by remember { mutableIntStateOf(0) }
    Column(Modifier.padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Log a class", style = MaterialTheme.typography.titleLarge)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.swoll.app.domain.ActivityType.entries.forEach { t ->
                androidx.compose.material3.FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
            }
        }
        com.swoll.app.ui.common.Stepper("minutes", minutes.toString(),
            onMinus = { minutes = (minutes - 5).coerceAtLeast(5) }, onPlus = { minutes = (minutes + 5).coerceAtMost(600) },
            modifier = Modifier.fillMaxWidth())
        Text("When", style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val today = java.time.LocalDate.now()
            (0..6).forEach { ago ->
                val label = when (ago) {
                    0 -> "Today"
                    1 -> "Yesterday"
                    else -> today.minusDays(ago.toLong()).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                }
                androidx.compose.material3.FilterChip(selected = daysAgo == ago, onClick = { daysAgo = ago }, label = { Text(label) })
            }
        }
        Button(onClick = { type?.let { onSave(it, minutes, daysAgo) } }, enabled = type != null, modifier = Modifier.fillMaxWidth()) {
            Text(type?.let { "Log ${it.label}" } ?: "Pick a class")
        }
    }
}

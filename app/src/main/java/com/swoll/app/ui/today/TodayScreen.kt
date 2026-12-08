package com.swoll.app.ui.today

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import com.swoll.app.ui.common.SectionCard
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
    val recovery: RecoverySnapshot = RecoverySnapshot(),
    val healthConnected: Boolean = false,
    val healthAvailable: Boolean = false,
    val workoutInProgress: Boolean = false,
    val requestPermissions: Set<String> = emptySet(),
    val onboarded: Boolean = true,
    val error: String? = null,
)

class TodayViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(TodayState())
    val state: StateFlow<TodayState> = _state

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        c.ready()
        runCatching {
            val p = c.profile.get()
            val connected = c.healthManager.available && c.healthManager.connected()
            val recovery = if (connected) c.health.refreshToday() else c.health.today()
            _state.value = TodayState(
                loading = false, location = p.currentLocation, units = p.units,
                plan = c.workouts.plan(p.currentLocation), recovery = recovery,
                healthConnected = connected, healthAvailable = c.healthManager.available,
                workoutInProgress = c.workouts.active() != null, onboarded = p.onboarded,
                requestPermissions = c.healthManager.requestablePermissions(),
            )
        }.onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    fun setLocation(location: Location) = viewModelScope.launch {
        c.profile.setLocation(location)
        _state.update { it.copy(location = location, plan = c.workouts.plan(location)) }
    }

    suspend fun assess(energy: Int, soreness: Int): ReadinessResult {
        val b = c.health.baseline()
        return ReadinessEngine.assess(_state.value.recovery, b.restingHr, b.hrv, energy, soreness)
    }

    suspend fun start(result: ReadinessResult, energy: Int, soreness: Int) {
        c.workouts.start(_state.value.location, result.scale, energy, soreness)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(onOpenWorkout: () -> Unit, onOpenOnboarding: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { TodayViewModel(it) }
    val s by vm.state.collectAsStateWithLifecycle()
    var checkIn by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(HealthConnectManager.requestContract()) { vm.refresh() }

    LaunchedEffect(Unit) { vm.refresh() }

    LazyColumn(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Spacer(Modifier.height(8.dp)) }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Location.entries.forEachIndexed { i, loc ->
                    SegmentedButton(
                        selected = s.location == loc, onClick = { vm.setLocation(loc) },
                        shape = SegmentedButtonDefaults.itemShape(i, Location.entries.size),
                    ) { Text(loc.label) }
                }
            }
        }
        if (!s.onboarded) item {
            SectionCard("Meet your coach") {
                Text("Chat with Coach to set your goals, schedule, equipment and any injuries. Until then you're on a beginner full-body plan.")
                Button(onClick = onOpenOnboarding) { Text("Start onboarding chat") }
            }
        }
        item { RecoveryCard(s, onConnect = { permissions.launch(s.requestPermissions) }) }
        s.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        s.plan?.let { plan ->
            item {
                Text(plan.day?.day?.name ?: "No program", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                plan.day?.day?.focus?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            items(plan.items, key = { it.slot?.id ?: it.exercise.id }) { item ->
                SectionCard {
                    Text(item.exercise.name, style = MaterialTheme.typography.titleMedium)
                    val target = if (Loading.isLoaded(item.exercise.loadType) && item.recommendation.weightKg > 0) {
                        " @ ${Loading.display(item.recommendation.weightKg, s.units)}"
                    } else ""
                    Text("${item.sets} x ${item.repLow}-${item.repHigh}$target")
                    if (item.substituted) AssistChip(onClick = {}, label = { Text("Swapped from ${item.original.name} for ${s.location.label}") })
                    if (!item.fits) Text("Nothing in the library fits this location; ask Coach for an alternative.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item {
            Button(
                onClick = { if (s.workoutInProgress) onOpenWorkout() else checkIn = true },
                enabled = s.plan?.items?.isNotEmpty() == true || s.workoutInProgress,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(if (s.workoutInProgress) "Resume workout" else "Start workout") }
            Spacer(Modifier.height(96.dp))
        }
    }

    if (checkIn) {
        ModalBottomSheet(onDismissRequest = { checkIn = false }) {
            ReadinessCheckInSheet(vm, onStarted = { checkIn = false; vm.refresh(); onOpenWorkout() })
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
        } else if (r.isEmpty) {
            Text("No sleep or heart data yet today. Wear your watch to bed to get readiness insights.")
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("Sleep", r.sleepMinutes?.let { "${it / 60}h ${it % 60}m" })
                Metric("Resting HR", r.restingHeartRate?.let { "${it.toInt()} bpm" })
                Metric("HRV", r.hrvRmssdMs?.let { "${it.toInt()} ms" })
                Metric("Steps", r.steps?.toString())
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "--", style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall)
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
        result?.let { r ->
            SectionCard("Today's plan") {
                Text(r.scale.label, fontWeight = FontWeight.SemiBold)
                if (r.reasons.isNotEmpty()) Text("Because of: ${r.reasons.joinToString()}.")
            }
        }
        Button(
            onClick = {
                scope.launch {
                    val r = result
                    if (r == null) {
                        result = vm.assess(energy, soreness)
                    } else {
                        vm.start(r, energy, soreness)
                        onStarted()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (result == null) "Check readiness" else "Start workout") }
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
            ) { Text(text, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

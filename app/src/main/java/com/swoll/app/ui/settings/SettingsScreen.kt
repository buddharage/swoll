package com.swoll.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.swoll.app.AppContainer
import com.swoll.app.coach.CoachClient
import com.swoll.app.coach.COACH_MODEL
import com.swoll.app.data.db.LocationEquipmentEntity
import com.swoll.app.data.db.UserProfileEntity
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Location
import com.swoll.app.domain.Units
import com.swoll.app.health.HealthConnectManager
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.appViewModel
import com.swoll.app.update.UpdateState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(val c: AppContainer) : ViewModel() {
    val profile: StateFlow<UserProfileEntity?> = c.profile.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val equipment: StateFlow<List<LocationEquipmentEntity>> = c.profile.observeEquipment().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val healthConnected = MutableStateFlow(false)
    val hasKey = MutableStateFlow(c.apiKeys.hasKey)
    val requestable = MutableStateFlow<Set<String>>(emptySet())

    fun refresh() = viewModelScope.launch {
        healthConnected.value = c.healthManager.available && c.healthManager.connected()
        requestable.value = c.healthManager.requestablePermissions()
        hasKey.value = c.apiKeys.hasKey
    }

    fun setUnits(u: Units) = viewModelScope.launch { c.profile.setUnits(u) }

    fun redoOnboarding(then: () -> Unit) = viewModelScope.launch {
        c.coach.reset(com.swoll.app.coach.CoachRepository.ONBOARDING)
        then()
    }

    fun toggle(location: Location, e: Equipment, current: Set<Equipment>) = viewModelScope.launch {
        c.profile.setEquipment(location, if (e in current) current - e else current + e)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onApiKey: () -> Unit, onOnboarding: () -> Unit, onSync: () -> Unit, onCredits: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { SettingsViewModel(it) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val equipment by vm.equipment.collectAsStateWithLifecycle()
    val connected by vm.healthConnected.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(HealthConnectManager.requestContract()) { vm.refresh() }
    LaunchedEffect(Unit) { vm.refresh() }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        SectionCard("AI Coach") {
            Text(if (hasKey) "API key saved. Coach uses $COACH_MODEL." else "Add your Anthropic API key to enable Coach.")
            Button(onClick = onApiKey) { Text(if (hasKey) "Change or test key" else "Add API key") }
            OutlinedButton(onClick = { vm.redoOnboarding(onOnboarding) }) { Text("Redo onboarding chat") }
        }
        SectionCard("Units") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Units.entries.forEachIndexed { i, u ->
                    SegmentedButton(profile?.units == u, { vm.setUnits(u) }, SegmentedButtonDefaults.itemShape(i, Units.entries.size)) { Text(u.name.lowercase()) }
                }
            }
        }
        SectionCard("Health Connect") {
            if (!vm.c.healthManager.available) {
                Text("Health Connect isn't available on this device.")
            } else {
                Text(if (connected) "Connected: reading recovery data and saving workouts." else "Not connected.")
                OutlinedButton(onClick = { permissions.launch(vm.requestable.value) }) { Text(if (connected) "Review permissions" else "Connect") }
            }
        }
        Location.entries.filter { it != Location.BODYWEIGHT }.forEach { loc ->
            val current = equipment.firstOrNull { it.location == loc }?.equipment.orEmpty()
            SectionCard("${loc.label} equipment") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Equipment.entries.forEach { e ->
                        FilterChip(selected = e in current, onClick = { vm.toggle(loc, e, current) }, label = { Text(e.label) })
                    }
                }
            }
        }
        SectionCard("Cloud sync") {
            Text("Sync your training data to Supabase so Claude or Gemini can read it through the MCP server.")
            OutlinedButton(onClick = onSync) { Text("Sync settings") }
        }
        UpdateCard(vm.c)
        OutlinedButton(onClick = onCredits) { Text("Credits and licences") }
        Spacer(Modifier.height(96.dp))
    }
}

@Composable
fun ApiKeyScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { SettingsViewModel(it) }
    var key by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Anthropic API key", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Create a key in the Claude Console (console.anthropic.com > API keys). It's encrypted with a key held in this phone's secure hardware and never synced.")
        OutlinedTextField(
            value = key, onValueChange = { key = it }, label = { Text(if (vm.c.apiKeys.hasKey) "Replace key" else "sk-ant-...") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !testing && (key.isNotBlank() || vm.c.apiKeys.hasKey),
            onClick = {
                if (key.isNotBlank()) vm.c.apiKeys.set(key)
                key = ""
                testing = true
                status = "Testing..."
                scope.launch {
                    status = vm.c.coach.testConnection().fold({ "Connected. Coach says: $it" }, { CoachClient.describe(it) })
                    testing = false
                    vm.refresh()
                }
            },
        ) { Text(if (key.isNotBlank()) "Save and test connection" else "Test connection") }
        status?.let { Text(it) }
        if (vm.c.apiKeys.hasKey) OutlinedButton(onClick = { vm.c.apiKeys.clear(); vm.refresh(); status = "Key removed." }) { Text("Remove key") }
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
fun CreditsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.swoll.app.SwollApp
    val authors = androidx.compose.runtime.produceState(emptyList<String>()) {
        value = app.container.workouts.library().values.filter { it.videoUrl != null }
            .map { "${it.name}: ${it.videoAuthor}" }.sorted()
    }.value
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Credits", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        SectionCard("Exercise instructions and photos") {
            Text("free-exercise-db by yuhonas (github.com/yuhonas/free-exercise-db), released into the public domain under the Unlicense.")
        }
        SectionCard("Exercise videos") {
            Text("Streamed from wger.de, licensed CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0). Authors:")
            authors.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        SectionCard("Charts") { Text("Vico by Patryk Goworowski and Patrick Michalik, Apache 2.0.") }
        SectionCard("App icon") { Text("Flexed biceps from Noto Emoji by Google (github.com/googlefonts/noto-emoji), Apache 2.0.") }
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun UpdateCard(c: AppContainer) {
    val updater = c.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    SectionCard("App updates") {
        Text("Version ${updater.currentVersion}.")
        when (val s = state) {
            UpdateState.Idle -> Unit
            UpdateState.Checking -> Text("Checking...")
            UpdateState.UpToDate -> Text("You're on the latest version.")
            is UpdateState.Available -> Text("Version ${s.release.version} is available.")
            is UpdateState.Downloading -> Text("Downloading ${s.release.version}...")
            is UpdateState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
        }
        val available = state as? UpdateState.Available
        if (available != null) {
            Button(onClick = { scope.launch { updater.install(available.release) } }) { Text("Download and install") }
        } else {
            OutlinedButton(
                onClick = { scope.launch { updater.check() } },
                enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
            ) { Text("Check for updates") }
        }
    }
}

package com.swoll.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import kotlin.math.roundToInt
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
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
    /** Requestable permissions not yet granted; the request screen only shows something when this isn't empty. */
    val missing = MutableStateFlow<Set<String>>(emptySet())

    fun refresh() = viewModelScope.launch {
        healthConnected.value = c.healthManager.available && c.healthManager.connected()
        requestable.value = c.healthManager.requestablePermissions()
        missing.value = requestable.value - c.healthManager.grantedPermissions()
        hasKey.value = c.apiKeys.hasKey
    }

    fun setUnits(u: Units) = viewModelScope.launch { c.profile.setUnits(u) }

    /** Latest Health Connect weigh-in: the source of truth for current weight when it exists. */
    val healthWeight = MutableStateFlow<com.swoll.app.health.WeightPoint?>(null)
    fun loadHealthWeight() = viewModelScope.launch {
        healthWeight.value = runCatching { c.healthManager.readWeightHistory(365).lastOrNull() }.getOrNull()
    }

    /** [weightKg] is only saved when Health Connect has no weight; otherwise the profile keeps its fallback value. */
    fun saveBody(weightKg: Double?, birthDate: java.time.LocalDate?, heightCm: Double?, sex: com.swoll.app.domain.Sex?) = viewModelScope.launch {
        val fromHealth = healthWeight.value != null
        c.profile.update { p ->
            p.copy(
                bodyWeightKg = if (fromHealth) p.bodyWeightKg else weightKg,
                birthDate = birthDate?.toString(), birthYear = birthDate?.year,
                heightCm = heightCm, sex = sex,
            )
        }
        c.sync.syncIfSignedIn()
    }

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
    // On every resume, so the card is current after coming back from Health Connect's own screens.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { vm.refresh(); onPauseOrDispose { } }
    val missing by vm.missing.collectAsStateWithLifecycle()

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.swoll.app.ui.common.ScreenTitle("Settings")
        SectionCard("AI Coach") {
            Text(if (hasKey) "API key saved. Coach uses $COACH_MODEL." else "Add your Anthropic API key to enable Coach.")
            Button(onClick = onApiKey) { Text(if (hasKey) "Change or test key" else "Add API key") }
            OutlinedButton(onClick = { vm.redoOnboarding(onOnboarding) }) { Text("Redo onboarding chat") }
        }
        profile?.let { BodyCard(it, vm) }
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
                if (missing.isNotEmpty()) OutlinedButton(onClick = { permissions.launch(missing) }) { Text(if (connected) "Allow the rest" else "Connect") }
                val context = androidx.compose.ui.platform.LocalContext.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (connected) TextButton(onClick = {
                        runCatching { context.startActivity(HealthConnectManager.managePermissionsIntent(context)) }
                    }) { Text("Manage permissions") }
                    TextButton(onClick = {
                        runCatching { context.startActivity(androidx.health.connect.client.HealthConnectClient.getHealthConnectManageDataIntent(context)) }
                    }) { Text("Open Health Connect") }
                }
                if (connected) Text("To reset, open Manage permissions, turn Swoll's access off, then back on. Swoll only sees data other apps have shared with Health Connect.", style = MaterialTheme.typography.bodySmall)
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
            Text("Back up your training data to your own Supabase project, so a reinstall or a new phone picks up where you left off.")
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
    com.swoll.app.ui.common.SubScreen("Anthropic API key", onBack, modifier) {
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
    }
}

@Composable
fun CreditsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.swoll.app.SwollApp
    val authors = androidx.compose.runtime.produceState(emptyList<String>()) {
        value = app.container.workouts.library().values.filter { it.videoUrl != null }
            .map { "${it.name}: ${it.videoAuthor}" }.sorted()
    }.value
    com.swoll.app.ui.common.SubScreen("Credits", onBack, modifier) {
        SectionCard("Exercise instructions and photos") {
            Text("free-exercise-db by yuhonas (github.com/yuhonas/free-exercise-db), released into the public domain under the Unlicense.")
        }
        SectionCard("Exercise videos") {
            Text("Streamed from wger.de, licensed CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0). Authors:")
            authors.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        SectionCard("Charts") { Text("Vico by Patryk Goworowski and Patrick Michalik, Apache 2.0.") }
        SectionCard("App icon") { Text("Flexed biceps from Noto Emoji by Google (github.com/googlefonts/noto-emoji), Apache 2.0.") }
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BodyCard(p: UserProfileEntity, vm: SettingsViewModel) {
    val units = p.units
    val lb = units == Units.LB
    val unit = if (lb) "lb" else "kg"
    val health by vm.healthWeight.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadHealthWeight() }
    fun num(d: Double?) = d?.let { "%.1f".format(it).removeSuffix(".0") } ?: ""
    var weight by remember(p.bodyWeightKg, units) { mutableStateOf(num(p.bodyWeightKg?.let { com.swoll.app.domain.kgToUnit(it, units) })) }
    var birth by remember(p.birthDate) { mutableStateOf(p.birthDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }) }
    val totalIn = p.heightCm?.let { (it / 2.54).roundToInt() }
    var feet by remember(p.heightCm, units) { mutableStateOf(totalIn?.let { (it / 12).toString() } ?: "") }
    var inches by remember(p.heightCm, units) { mutableStateOf(totalIn?.let { (it % 12).toString() } ?: "") }
    var cm by remember(p.heightCm, units) { mutableStateOf(num(p.heightCm)) }
    var sex by remember(p.sex) { mutableStateOf(p.sex) }
    var saved by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val numeric = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
    val dateFormat = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")

    SectionCard("About you") {
        Text("Used to tailor your program and estimate calories. Leave any of these blank.", style = MaterialTheme.typography.bodySmall)
        val h = health
        if (h != null) {
            Text("Current weight", style = MaterialTheme.typography.labelLarge)
            Text("${num(com.swoll.app.domain.kgToUnit(h.kg, units))} $unit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
            Text("From Health Connect, ${h.time.atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(dateFormat)}. Log new weigh-ins in Google Health, Fitbit or your scale's app.", style = MaterialTheme.typography.bodySmall)
        } else {
            OutlinedTextField(weight, { weight = it; saved = false }, label = { Text("Current weight ($unit)") }, singleLine = true, keyboardOptions = numeric, modifier = Modifier.fillMaxWidth())
            Text("Connect Health Connect with weight access to fill this in automatically.", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
            Text(birth?.let { "Born ${it.format(dateFormat)} (age ${java.time.Period.between(it, java.time.LocalDate.now()).years})" } ?: "Set date of birth")
        }
        if (lb) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(feet, { feet = it; saved = false }, label = { Text("Height (ft)") }, singleLine = true, keyboardOptions = numeric, modifier = Modifier.weight(1f))
                OutlinedTextField(inches, { inches = it; saved = false }, label = { Text("(in)") }, singleLine = true, keyboardOptions = numeric, modifier = Modifier.weight(1f))
            }
        } else {
            OutlinedTextField(cm, { cm = it; saved = false }, label = { Text("Height (cm)") }, singleLine = true, keyboardOptions = numeric, modifier = Modifier.fillMaxWidth())
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf<com.swoll.app.domain.Sex?>(com.swoll.app.domain.Sex.MALE, com.swoll.app.domain.Sex.FEMALE, null)
            options.forEachIndexed { i, o ->
                SegmentedButton(sex == o, { sex = o; saved = false }, SegmentedButtonDefaults.itemShape(i, options.size)) { Text(o?.label ?: "Not set") }
            }
        }
        val w = weight.toDoubleOrNull()?.takeIf { it in (if (lb) 50.0..700.0 else 20.0..320.0) }
        val heightCm: Double? = if (lb) {
            val f = feet.toIntOrNull(); val i = inches.ifBlank { "0" }.toDoubleOrNull()
            if (f != null && i != null && i in 0.0..11.99) ((f * 12 + i) * 2.54).takeIf { it in 90.0..245.0 } else null
        } else cm.toDoubleOrNull()?.takeIf { it in 90.0..245.0 }
        val heightBlank = if (lb) feet.isBlank() && inches.isBlank() else cm.isBlank()
        val invalid = (health == null && weight.isNotBlank() && w == null) || (!heightBlank && heightCm == null)
        if (invalid) Text("Check the numbers: one is out of range.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = { vm.saveBody(w?.let { com.swoll.app.domain.unitToKg(it, units) }, birth, heightCm, sex); saved = true },
            enabled = !invalid,
        ) { Text(if (saved) "Saved" else "Save") }
    }

    if (picking) {
        val zone = java.time.ZoneOffset.UTC
        val state = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = (birth ?: java.time.LocalDate.now().minusYears(30)).atStartOfDay(zone).toInstant().toEpochMilli(),
            yearRange = (java.time.LocalDate.now().year - 100)..(java.time.LocalDate.now().year - 10),
        )
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { birth = java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate(); saved = false }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { androidx.compose.material3.DatePicker(state) }
    }
}

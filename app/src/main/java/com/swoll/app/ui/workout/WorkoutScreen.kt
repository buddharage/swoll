package com.swoll.app.ui.workout

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.swoll.app.data.db.SetLogEntity
import com.swoll.app.data.repo.LiveExercise
import com.swoll.app.domain.LoadType
import com.swoll.app.domain.Loading
import com.swoll.app.domain.Units
import com.swoll.app.domain.kgToUnit
import com.swoll.app.domain.unitToKg
import com.swoll.app.timer.RestTimer
import com.swoll.app.domain.ProgressionEngine
import com.swoll.app.ui.common.AssetImage
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.Stepper
import com.swoll.app.ui.common.appViewModel
import com.swoll.app.ui.theme.HeroBrush
import com.swoll.app.ui.theme.HeroStart
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun WorkoutScreen(onFinished: () -> Unit, onExit: () -> Unit, onOpenCoach: () -> Unit, modifier: Modifier = Modifier) {
    val vm = appViewModel { WorkoutViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val units by vm.units.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val session = live
    val context = androidx.compose.ui.platform.LocalContext.current
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}
    // The rest timer's lock-screen controls and end-of-rest alert need this on Android 13+.
    LaunchedEffect(Unit) {
        val perm = android.Manifest.permission.POST_NOTIFICATIONS
        if (context.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) notifications.launch(perm)
    }

    if (session == null) {
        Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("No workout in progress.")
            Button(onClick = onExit) { Text("Back to Today") }
        }
        return
    }

    val totalSets = session.exercises.sumOf { it.entry.targetSets }
    val doneSets = session.exercises.sumOf { minOf(it.workingDone, it.entry.targetSets) }
    val loggedAnything = session.exercises.any { it.sets.isNotEmpty() } || session.session.warmupDone
    val allDone = session.exercises.all { it.complete }
    val active = session.current
    val timer by RestTimer.state.collectAsStateWithLifecycle()
    // Covers a timer already running when the last exercise is skipped, including its lock-screen notification.
    LaunchedEffect(allDone) { if (allDone) RestTimer.stop() }
    val progress by animateFloatAsState(if (totalSets == 0) 0f else doneSets / totalSets.toFloat(), label = "workoutProgress")

    // The rest timer sits above the list, not in it, so it stays on screen however far the user scrolls.
    Column(modifier.padding(horizontal = 16.dp)) {
        if (timer != null && !allDone) RestTimerBanner(Modifier.padding(top = 8.dp))
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                    Column(Modifier.fillMaxWidth().background(HeroBrush).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(session.session.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                                ElapsedText(session.session.startedAt)
                            }
                            // Only finishing gets the bold pill; ending early shouldn't look like the main action.
                            if (allDone) Button(
                                onClick = { confirmFinish = true },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = HeroStart),
                            ) { Text("Finish", fontWeight = FontWeight.Bold) }
                            else TextButton(onClick = { confirmFinish = true }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("End early") }
                            IconButton(onClick = onOpenCoach) { Icon(Icons.Default.Face, "Ask Coach", tint = Color.White) }
                            Box {
                                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More workout actions", tint = Color.White) }
                                DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Abandon workout") }, onClick = { menuOpen = false; confirmDiscard = true })
                                }
                            }
                        }
                        if (session.session.readiness.name != "NORMAL") Text("Adjusted: ${session.session.readiness.label}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                        Text("$doneSets of $totalSets sets", style = MaterialTheme.typography.labelLarge, color = Color.White)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = Color.White, trackColor = Color.White.copy(alpha = 0.3f),
                        )
                    }
                }
            }
            message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (allDone) item {
                SectionCard("All exercises done") {
                    Text("Nice work. Finish to save this workout.")
                    Button(onClick = { confirmFinish = true }, modifier = Modifier.fillMaxWidth()) { Text("Finish workout") }
                }
            }
            if (!session.session.warmupDone) item {
                val custom by vm.customWarmup.collectAsStateWithLifecycle()
                val health by vm.healthNotes.collectAsStateWithLifecycle()
                val drills by vm.warmupDrills.collectAsStateWithLifecycle()
                // Folds away once a set is logged, so it stops pushing the current exercise off screen.
                val anySet = session.exercises.any { it.sets.isNotEmpty() }
                var warmupOpen by remember(anySet) { mutableStateOf(!anySet) }
                val title = if (drills.isEmpty()) "Warm-up" else "${(drills.sumOf { it.seconds } + 30) / 60}-minute warm-up"
                if (!warmupOpen) SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { warmupOpen = true }) { Text("Show") }
                        TextButton(onClick = vm::finishWarmup) { Text("Done") }
                    }
                } else
            SectionCard(title) {
                com.swoll.app.domain.StartingLoad.cautions(health).forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
                    if (custom != null) {
                        Text(custom!!)
                    } else {
                        drills.forEach { d ->
                            Text("${d.name} (${d.seconds}s)", fontWeight = FontWeight.Medium)
                            Text(d.cue, style = MaterialTheme.typography.bodySmall)
                        }
                        if (vm.hasCoach) OutlinedButton(onClick = vm::askCoachWarmup) { Text("Ask Coach for a custom warm-up") }
                    }
                    Button(onClick = vm::finishWarmup) { Text("Warm-up done") }
                }
            }
            items(session.exercises, key = { it.entry.id }) { e ->
                ExerciseCard(e, units, isCurrent = active?.entry?.id == e.entry.id, vm, onOpenCoach, Modifier.animateItem())
            }
        }
    }

    if (confirmFinish) {
        if (!loggedAnything) AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Nothing logged yet") },
            text = { Text("There's nothing to save. Abandon this workout so it doesn't count?") },
            confirmButton = { TextButton(onClick = { confirmFinish = false; vm.discard(onExit) }) { Text("Abandon") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        ) else AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text(if (allDone) "Finish workout?" else "End workout early?") },
            text = {
                Text(
                    if (allDone) "It will be saved and written to Health Connect."
                    else "You've done $doneSets of $totalSets sets. What you've logged is saved and counts; the rest is skipped. Weights only go up next time on lifts where you finished every set.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmFinish = false; vm.finish(onFinished) }) { Text(if (allDone) "Finish" else "End and save") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Abandon this workout?") },
        text = { Text("Nothing from this session is saved: its sets won't count toward your history, progress or Health Connect.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.discard(onExit) }) { Text("Abandon") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep going") } },
    )
}

@Composable
private fun ElapsedText(startedAt: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val s = (now - startedAt) / 1000
    Text("%d:%02d elapsed".format(s / 60, s % 60), style = MaterialTheme.typography.bodyMedium, color = Color.White)
}

@Composable
fun RestTimerBanner(modifier: Modifier = Modifier) {
    val state by RestTimer.state.collectAsStateWithLifecycle()
    val s = state ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val remaining = s.remainingSeconds(now)
    // Buttons use the banner's text colour: the default primary orange is unreadable on the violet container.
    val onBanner = MaterialTheme.colorScheme.onTertiaryContainer
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = onBanner)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (s.finished || remaining == 0) "Rest over" else "Rest", style = MaterialTheme.typography.labelLarge)
                    Text("%d:%02d".format(remaining / 60, remaining % 60), style = MaterialTheme.typography.displaySmall)
                }
                TextButton(onClick = RestTimer::stop, colors = ButtonDefaults.textButtonColors(contentColor = onBanner)) { Text("Skip", fontWeight = FontWeight.Bold) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = ButtonDefaults.outlinedButtonColors(contentColor = onBanner)
                val border = androidx.compose.foundation.BorderStroke(1.dp, onBanner)
                OutlinedButton(onClick = { RestTimer.adjust(-15) }, colors = colors, border = border, modifier = Modifier.weight(1f)) { Text("-15s") }
                OutlinedButton(onClick = { RestTimer.adjust(15) }, colors = colors, border = border, modifier = Modifier.weight(1f)) { Text("+15s") }
            }
        }
    }
}

@Composable
private fun ExerciseCard(e: LiveExercise, units: Units, isCurrent: Boolean, vm: WorkoutViewModel, onOpenCoach: () -> Unit, modifier: Modifier = Modifier) {
    var showCues by remember(e.entry.id) { mutableStateOf(false) }
    var showVideo by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SetLogEntity?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf(false) }
    var skipping by remember { mutableStateOf(false) }
    val loaded = Loading.isLoaded(e.exercise.loadType)
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when {
        e.complete -> scheme.secondaryContainer to scheme.onSecondaryContainer
        isCurrent -> scheme.primaryContainer to scheme.onPrimaryContainer
        else -> scheme.surfaceContainerHigh to scheme.onSurface
    }

    val containerColor by animateColorAsState(container, label = "cardContainer")
    val contentColor by animateColorAsState(content, label = "cardContent")
    val borderColor by animateColorAsState(if (isCurrent) scheme.primary else Color.Transparent, label = "cardBorder")
    // A quick bounce each time a set lands on this card.
    val pulse = remember { Animatable(1f) }
    var seenSets by remember(e.entry.id) { mutableIntStateOf(e.sets.size) }
    LaunchedEffect(e.sets.size) {
        if (e.sets.size > seenSets) {
            pulse.animateTo(1.03f, tween(90))
            pulse.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
        seenSets = e.sets.size
    }

    Card(
        modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
        border = androidx.compose.foundation.BorderStroke(2.dp, borderColor),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pick = if (!e.complete && !isCurrent) Modifier.clickable(onClickLabel = "Log this exercise next") { vm.select(e.entry.id) } else Modifier
                Column(Modifier.weight(1f).then(pick)) {
                    Text(e.exercise.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    val weight = e.entry.targetWeightKg?.takeIf { loaded && it > 0 }?.let { " @ ${Loading.display(it, units)}" } ?: ""
                    val unit = if (e.exercise.loadType == LoadType.TIMED) "s" else ""
                    Text("${e.workingDone}/${e.entry.targetSets} sets  ·  ${e.entry.repLow}-${e.entry.repHigh}$unit$weight")
                    if (e.setReps.isNotEmpty()) Text("Aim: ${e.setReps.joinToString(", ")}$unit", style = MaterialTheme.typography.bodySmall)
                }
                if (e.complete) Text("Done ✓", fontWeight = FontWeight.Bold)
                if (!e.complete) Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More actions for ${e.exercise.name}") }
                    DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Swap exercise") }, onClick = { menuOpen = false; swapping = true })
                        DropdownMenuItem(
                            text = { Text(if (e.workingDone == 0 && e.sets.isEmpty()) "Skip this exercise" else "Skip remaining sets") },
                            onClick = { menuOpen = false; skipping = true },
                        )
                        DropdownMenuItem(text = { Text("Ask Coach") }, onClick = { menuOpen = false; onOpenCoach() })
                    }
                }
            }
            if (e.lastTime.any { !it.isWarmup }) {
                Text(
                    "Last time: " + e.lastTime.filter { !it.isWarmup }.joinToString { setText(it, units, loaded) },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!e.complete && !isCurrent) {
                    androidx.compose.material3.AssistChip(
                        onClick = { vm.select(e.entry.id) }, label = { Text("Do this next", fontWeight = FontWeight.SemiBold) },
                        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(labelColor = contentColor),
                    )
                }
                FilterChip(selected = showCues, onClick = { showCues = !showCues }, label = { Text("Form cues") }, colors = chipColors())
                if (e.exercise.videoUrl != null) FilterChip(selected = false, onClick = { showVideo = true }, label = { Text("Watch video") }, colors = chipColors())
            }
            AnimatedVisibility(showCues) { FormCues(e) }
            if (e.warmups.isNotEmpty() && e.workingDone == 0 && loaded) {
                Text(
                    "Warm-up ramp: " + e.warmups.joinToString("  →  ") { "${Loading.display(it.weightKg, units)} × ${it.reps}" },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            e.sets.forEach { set ->
                Text(
                    (if (set.isWarmup) "Warm-up: " else "Set ${set.setIndex + 1}: ") + setText(set, units, loaded) + (set.rpe?.let { "  ·  RPE $it" } ?: ""),
                    modifier = Modifier.fillMaxWidth().clickable { editing = set }.padding(vertical = 12.dp),
                )
            }
            AnimatedVisibility(!e.complete && isCurrent) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    SetLogger(e, units, vm)
                }
            }
        }
    }

    if (showVideo) AlertDialog(
        onDismissRequest = { showVideo = false },
        confirmButton = { TextButton(onClick = { showVideo = false }) { Text("Close") } },
        title = { Text(e.exercise.name) },
        text = {
            Column {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setVideoURI(Uri.parse(e.exercise.videoUrl))
                            setOnPreparedListener { it.isLooping = true; start() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
                Text("Video: ${e.exercise.videoAuthor} via wger.de, ${e.exercise.videoLicense}", style = MaterialTheme.typography.labelSmall)
            }
        },
    )
    editing?.let { set ->
        EditSetDialog(
            set, units, e.exercise.loadType, onDismiss = { editing = null },
            onSave = { kg, reps, rpe, warm -> vm.editSet(set.id, kg, reps, rpe, warm) },
            onDelete = { vm.deleteSet(set.id) },
        )
    }
    if (swapping) SwapDialog(e, vm, onDismiss = { swapping = false })
    if (skipping) AlertDialog(
        onDismissRequest = { skipping = false },
        title = { Text(if (e.sets.isEmpty()) "Skip ${e.exercise.name}?" else "Skip the rest of ${e.exercise.name}?") },
        text = {
            Text(
                if (e.sets.isEmpty()) "It's taken out of today's workout."
                else "You keep the ${e.workingDone} set${if (e.workingDone == 1) "" else "s"} you've done; the rest are dropped. Weight only goes up next time if you finish every set.",
            )
        },
        confirmButton = { TextButton(onClick = { skipping = false; vm.skip(e) }) { Text("Skip") } },
        dismissButton = { TextButton(onClick = { skipping = false }) { Text("Keep it") } },
    )
}

@Composable
private fun SwapDialog(e: LiveExercise, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    var jointFriendly by remember { mutableStateOf(false) }
    var taken by remember { mutableStateOf(emptySet<com.swoll.app.domain.Equipment>()) }
    val options by androidx.compose.runtime.produceState<List<com.swoll.app.data.db.ExerciseEntity>?>(null, jointFriendly, taken) {
        value = vm.alternatives(e, jointFriendly, taken)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Swap ${e.exercise.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = jointFriendly, onClick = { jointFriendly = !jointFriendly }, label = { Text("Joint-friendly only") })
                // Picks the one item that's occupied: a taken rack shouldn't also rule out the bench a dumbbell press needs.
                if (e.exercise.equipment.isNotEmpty()) {
                    Text("Taken right now:", style = MaterialTheme.typography.labelMedium)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        e.exercise.equipment.forEach { eq ->
                            FilterChip(selected = eq in taken, onClick = { taken = if (eq in taken) taken - eq else taken + eq }, label = { Text(eq.label) })
                        }
                    }
                }
                when (val list = options) {
                    null -> Text("Finding options...")
                    emptyList<com.swoll.app.data.db.ExerciseEntity>() -> Text("Nothing in the library fits your equipment here. Ask Coach for ideas.")
                    else -> list.take(8).forEach { alt ->
                        Text(
                            alt.name + if (alt.jointFriendly) "  ·  joint-friendly" else "",
                            modifier = Modifier.fillMaxWidth().clickable { vm.swap(e, alt.id); onDismiss() }.padding(vertical = 10.dp),
                        )
                    }
                }
                if (e.workingDone > 0) Text("Sets you've done stay with ${e.exercise.name}; the rest move to the new exercise.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FormCues(e: LiveExercise) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        e.exercise.imagePaths.firstOrNull()?.let { AssetImage(it, e.exercise.name) }
        Cue("Setup", e.exercise.setup)
        Cue("Execution", e.exercise.execution)
        Cue("Breathing", e.exercise.breathing)
        Cue("Avoid", "1. ${e.exercise.mistake1}\n2. ${e.exercise.mistake2}")
    }
}

@Composable
private fun Cue(title: String, text: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

private fun setText(s: SetLogEntity, units: Units, loaded: Boolean) =
    if (loaded && s.weightKg > 0) "${Loading.display(s.weightKg, units)} × ${s.reps}" else "${s.reps}"

@Composable
private fun SetLogger(e: LiveExercise, units: Units, vm: WorkoutViewModel) {
    val prefill = vm.prefill(e)
    val loaded = Loading.isLoaded(e.exercise.loadType)
    val step = Loading.increment(e.exercise.loadType, units).takeIf { it > 0 } ?: if (units == Units.LB) 5.0 else 2.0
    val key = e.sets.size
    // Keyed on the prefill too, so a target Coach or sync changes mid-workout shows up in the fields.
    var weight by remember(e.entry.id, key, prefill) { mutableDoubleStateOf(kgToUnit(prefill.weightKg, units).roundTo(step)) }
    var reps by remember(e.entry.id, key, prefill) { mutableIntStateOf(prefill.reps) }
    var warmup by remember(e.entry.id, key, prefill) { mutableStateOf(prefill.isWarmup) }
    // Unrated until touched, so an untouched slider doesn't log a 7 nobody chose.
    var rpe by remember(e.entry.id, key) { mutableStateOf<Float?>(null) }
    val timed = e.exercise.loadType == LoadType.TIMED
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = warmup, onClick = { warmup = !warmup }, label = { Text("Warm-up set") }, colors = chipColors())
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        if ((loaded && !timed) || (timed && weight > 0)) {
            Stepper(
                if (units == Units.LB) "lb" else "kg", weight.fmt(), onMinus = { weight = (weight - step).coerceAtLeast(0.0) }, onPlus = { weight += step },
                onEntered = { weight = it.coerceAtMost(MAX_WEIGHT[units]!!) }, decimals = true,
            )
        }
        Stepper(
            if (timed) "seconds" else "reps", reps.toString(), onMinus = { reps = (reps - if (timed) 5 else 1).coerceAtLeast(0) }, onPlus = { reps += if (timed) 5 else 1 },
            onEntered = { reps = it.toInt().coerceAtMost(500) },
        )
    }
    if (timed) HoldTimer(e.entry.id, key, prefill.reps) { reps = it }
    if (!warmup) RpeSlider(rpe) { rpe = it }
    Button(
        onClick = {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            vm.logSet(e, unitToKg(weight, units), reps, if (warmup) null else rpe?.roundToInt(), warmup)
        },
        // Stays on screen while the logger collapses after the last set; this stops an extra tap logging one more.
        enabled = !e.complete,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text(if (warmup) "Log warm-up set" else "Log set ${e.workingDone + 1}") }
}

/**
 * Count-up stopwatch for timed holds. Stopping it fills the seconds field, which stays editable before logging.
 *
 * Keeps the start time rather than a tick count, so elapsed time stays right while the screen is off.
 */
@Composable
private fun HoldTimer(entryId: String, setKey: Int, target: Int, onStop: (Int) -> Unit) {
    var startedAt by androidx.compose.runtime.saveable.rememberSaveable(entryId, setKey) { mutableStateOf<Long?>(null) }
    var stoppedSecs by androidx.compose.runtime.saveable.rememberSaveable(entryId, setKey) { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val start = startedAt
    LaunchedEffect(start) { while (start != null) { now = System.currentTimeMillis(); delay(250) } }
    val elapsed = if (start == null) stoppedSecs else ((now - start) / 1000).toInt()
    val reached = target > 0 && elapsed >= target
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // One buzz when the target passes, so a plank doesn't need eyes on the screen.
    LaunchedEffect(start, reached) { if (start != null && reached) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("%d:%02d".format(elapsed / 60, elapsed % 60), style = MaterialTheme.typography.displaySmall)
            if (target > 0) Text(if (reached) "Target ${target}s reached" else "Target ${target}s", style = MaterialTheme.typography.bodySmall)
        }
        if (start == null) {
            Button(onClick = { now = System.currentTimeMillis(); startedAt = now }) { Text(if (stoppedSecs > 0) "Restart" else "Start timer") }
        } else {
            Button(onClick = {
                val secs = ((System.currentTimeMillis() - start) / 1000).toInt()
                stoppedSecs = secs
                startedAt = null
                onStop(secs)
            }) { Text("Stop") }
        }
    }
}

private val MAX_WEIGHT = mapOf(Units.LB to 2000.0, Units.KG to 1000.0)

@Composable
private fun RpeSlider(rpe: Float?, onChange: (Float?) -> Unit) {
    // Easy and Hard steer the next session's targets (see ProgressionEngine); the slider stays for finer ratings.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val r = rpe?.roundToInt()
        FilterChip(selected = r != null && r <= ProgressionEngine.EASY_RPE, onClick = { onChange(if (r != null && r <= ProgressionEngine.EASY_RPE) null else ProgressionEngine.EASY_RPE.toFloat()) }, label = { Text("Easy") }, colors = chipColors())
        FilterChip(selected = r != null && r in (ProgressionEngine.EASY_RPE + 1) until ProgressionEngine.HARD_RPE, onClick = { onChange(if (r != null && r in (ProgressionEngine.EASY_RPE + 1) until ProgressionEngine.HARD_RPE) null else 8f) }, label = { Text("Good") }, colors = chipColors())
        FilterChip(selected = r != null && r >= ProgressionEngine.HARD_RPE, onClick = { onChange(if (r != null && r >= ProgressionEngine.HARD_RPE) null else ProgressionEngine.HARD_RPE.toFloat()) }, label = { Text("Hard") }, colors = chipColors())
    }
    if (rpe == null) return
    Text("Effort (RPE): ${rpe.roundToInt()}/10  ·  ${rpeHint(rpe.roundToInt())}", style = MaterialTheme.typography.bodySmall)
    Slider(value = rpe, onValueChange = { onChange(it) }, valueRange = 1f..10f, steps = 8)
}

/** Unselected chip labels follow the card's text colour, which is paired with its background. */
@Composable
private fun chipColors() = androidx.compose.material3.FilterChipDefaults.filterChipColors(
    labelColor = androidx.compose.material3.LocalContentColor.current,
)

private fun rpeHint(rpe: Int) = when {
    rpe >= 10 -> "couldn't do another rep"
    rpe == 9 -> "1 rep left"
    rpe == 8 -> "2 reps left"
    rpe == 7 -> "3 reps left"
    else -> "easy, lots left"
}

/** Edits a logged set. Delete asks again before it runs; Cancel is the dismiss button. */
@Composable
internal fun EditSetDialog(
    set: SetLogEntity, units: Units, loadType: LoadType, onDismiss: () -> Unit,
    onSave: (weightKg: Double, reps: Int, rpe: Int?, isWarmup: Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val loaded = Loading.isLoaded(loadType)
    val step = Loading.increment(loadType, units).takeIf { it > 0 } ?: if (units == Units.LB) 5.0 else 2.0
    var weight by remember { mutableDoubleStateOf(kgToUnit(set.weightKg, units).roundTo(0.5)) }
    var reps by remember { mutableIntStateOf(set.reps) }
    var warmup by remember { mutableStateOf(set.isWarmup) }
    var rpe by remember { mutableStateOf(set.rpe?.toFloat()) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit set") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loaded) Stepper(
                    if (units == Units.LB) "lb" else "kg", weight.fmt(), { weight = (weight - step).coerceAtLeast(0.0) }, { weight += step },
                    onEntered = { weight = it.coerceAtMost(MAX_WEIGHT[units]!!) }, decimals = true,
                )
                Stepper("reps", reps.toString(), { reps = (reps - 1).coerceAtLeast(0) }, { reps += 1 }, onEntered = { reps = it.toInt().coerceAtMost(500) })
                FilterChip(selected = warmup, onClick = { warmup = !warmup }, label = { Text("Warm-up set") })
                if (!warmup) RpeSlider(rpe) { rpe = it }
                TextButton(onClick = { confirmDelete = true }) { Text("Delete this set", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(unitToKg(weight, units), reps, if (warmup) null else rpe?.roundToInt(), warmup); onDismiss() }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this set?") },
        text = { Text("It's removed from this workout and your history.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(); onDismiss() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep it") } },
    )
}

private fun Double.roundTo(step: Double) = (this / step).roundToInt() * step
private fun Double.fmt() = if (this % 1.0 == 0.0) toInt().toString() else "%.1f".format(this)

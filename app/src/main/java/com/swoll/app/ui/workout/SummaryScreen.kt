package com.swoll.app.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swoll.app.SwollApp
import com.swoll.app.domain.Loading
import com.swoll.app.domain.PersonalRecord
import com.swoll.app.domain.Units
import com.swoll.app.ui.common.SectionCard

@Composable
fun SummaryScreen(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as SwollApp
    val result = app.container.lastFinish
    val units by produceState(Units.LB) { value = app.container.profile.get().units }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Workout complete", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (result == null) {
            Text("Nothing to show.")
        } else {
            val s = result.summary
            SectionCard("Totals") {
                Text("Total weight lifted: ${Loading.display(s.totalVolumeKg, units)}")
                Text("Working sets: ${s.workingSets}  ·  ${s.durationMinutes} min")
                result.session.totalKcal?.let { Text("About ${it.toInt()} kcal") }
                Text(if (result.savedToHealthConnect) "Saved to Health Connect." else "Not written to Health Connect (permission off).", style = MaterialTheme.typography.bodySmall)
            }
            SectionCard("Muscles trained") { Text(s.musclesTrained.joinToString { it.label }.ifEmpty { "None logged" }) }
            SectionCard("Personal records") {
                if (s.prs.isEmpty()) Text("No new PRs this time. Consistency is what builds them.")
                s.prs.forEach { pr ->
                    val what = when (pr.kind) {
                        PersonalRecord.Kind.WEIGHT -> "heaviest: ${Loading.display(pr.weightKg, units)} x ${pr.reps}"
                        PersonalRecord.Kind.REPS -> "most reps: ${pr.reps}" + if (pr.weightKg > 0) " @ ${Loading.display(pr.weightKg, units)}" else ""
                    }
                    Text("${pr.exerciseName}: $what", fontWeight = FontWeight.Medium)
                }
            }
            val coachTip by produceState<String?>(null) { value = app.container.coachExtras.tip() }
            SectionCard("Coach tip for next time") { Text(coachTip ?: result.tip) }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

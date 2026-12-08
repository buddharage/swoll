package com.swoll.app.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swoll.app.SwollApp
import com.swoll.app.domain.Loading
import com.swoll.app.domain.PlateCalculator
import com.swoll.app.domain.Units
import com.swoll.app.domain.WarmupSetGenerator
import com.swoll.app.domain.unitToKg
import com.swoll.app.ui.common.SectionCard
import com.swoll.app.ui.common.Stepper

/** Plate colours follow the common competition colour code so the picture matches the gym floor. */
private fun plateColor(plate: Double, units: Units): Color = when (if (units == Units.LB) plate / 2.2046 else plate) {
    in 24.0..26.0 -> Color(0xFFD32F2F)
    in 19.0..21.0 -> Color(0xFF1976D2)
    in 14.0..17.0 -> Color(0xFFFBC02D)
    in 9.0..12.0 -> Color(0xFF388E3C)
    else -> Color(0xFF9E9E9E)
}

@Composable
fun PlateCalculatorScreen(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as SwollApp
    val units by produceState(Units.LB) { value = app.container.profile.get().units }
    var target by remember(units) { mutableDoubleStateOf(if (units == Units.LB) 135.0 else 60.0) }
    val step = Loading.increment(com.swoll.app.domain.LoadType.BARBELL, units)
    val load = PlateCalculator.load(target, units)
    val unit = if (units == Units.LB) "lb" else "kg"

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Plate calculator", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Stepper("Target ($unit)", target.toInt().toString(), { target = (target - step).coerceAtLeast(Loading.barWeight(units)) }, { target += step }, Modifier.fillMaxWidth())
        SectionCard("Load each side") {
            Text("Bar: ${Loading.barWeight(units).toInt()} $unit")
            Text(if (load.perSide.isEmpty()) "Just the empty bar." else load.perSide.joinToString(" + ") { "${it.fmt()} $unit" }, fontWeight = FontWeight.SemiBold)
            if (load.remainder > 0.01) Text("Closest you can load: ${load.achievedTotal.fmt()} $unit (${load.remainder.fmt()} $unit short).", color = MaterialTheme.colorScheme.error)
            BarbellPicture(load.perSide, units)
        }
        SectionCard("Warm-up ramp for this weight") {
            val bench = app.container.workouts
            val squat = produceState<com.swoll.app.data.db.ExerciseEntity?>(null) { value = bench.library()["barbell_back_squat"] }.value
            if (squat != null) {
                val sets = WarmupSetGenerator.generate(squat, unitToKg(target, units), units)
                if (sets.isEmpty()) Text("No warm-up sets needed this light.")
                sets.forEach { Text("${Loading.display(it.weightKg, units)} x ${it.reps}") }
            }
        }
    }
}

@Composable
private fun BarbellPicture(perSide: List<Double>, units: Units) {
    val max = PlateCalculator.plates(units).max()
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val cy = size.height / 2
        drawRoundRect(Color.Gray, Offset(0f, cy - 6f), Size(size.width, 12f), CornerRadius(6f))
        var x = size.width / 2 + 40f
        val sleeveStart = x
        drawRect(Color.DarkGray, Offset(sleeveStart - 12f, cy - 22f), Size(12f, 44f))
        for (p in perSide) {
            val h = (size.height * (0.4f + 0.6f * (p / max).toFloat())).coerceAtMost(size.height)
            val w = 18f + 10f * (p / max).toFloat()
            drawRoundRect(plateColor(p, units), Offset(x, cy - h / 2), Size(w, h), CornerRadius(4f))
            x += w + 3f
        }
        var lx = size.width / 2 - 40f
        drawRect(Color.DarkGray, Offset(lx, cy - 22f), Size(12f, 44f))
        for (p in perSide) {
            val h = (size.height * (0.4f + 0.6f * (p / max).toFloat())).coerceAtMost(size.height)
            val w = 18f + 10f * (p / max).toFloat()
            lx -= w + 3f
            drawRoundRect(plateColor(p, units), Offset(lx, cy - h / 2), Size(w, h), CornerRadius(4f))
        }
    }
}

private fun Double.fmt() = if (this % 1.0 == 0.0) toInt().toString() else toString()

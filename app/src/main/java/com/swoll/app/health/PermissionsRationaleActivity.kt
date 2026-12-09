package com.swoll.app.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.swoll.app.ui.theme.SwollTheme

/** Shown from the Health Connect permission screen's privacy-policy link. */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SwollTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                        Text("How Swoll uses your health data", style = MaterialTheme.typography.headlineSmall)
                        Text(PRIVACY_POLICY, modifier = Modifier.padding(vertical = 16.dp))
                        Button(onClick = ::finish) { Text("Close") }
                    }
                }
            }
        }
    }

    companion object {
        const val PRIVACY_POLICY = """Swoll reads sleep, resting heart rate and heart rate variability to judge how recovered you are before a workout. It reads body weight to set starting weights and estimate calories, and shows your body weight, BMI and body fat on the Progress screen. Everything else it can read (activity, calories, distance, heart rate, blood oxygen, breathing rate, blood pressure and glucose, temperature, body composition, VO2 max, food, water, mindfulness and other apps' workouts) goes into the daily summaries below so the AI coach can see it. Swoll doesn't read menstrual, fertility or sexual activity data.

Swoll writes each finished workout as an exercise session with active and total calories, so it shows up alongside your other activity.

Daily summaries of all of this are stored on this phone and synced to your own Supabase project when you sign in to sync. They are sent to the AI coach (Anthropic's Claude API, using your own API key) when you ask it for advice, and to any AI app you connect to Swoll's MCP server.

Nothing is sold or shared with anyone else. You can revoke any permission at any time in Health Connect."""
    }
}

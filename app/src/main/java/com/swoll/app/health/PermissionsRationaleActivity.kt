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
        const val PRIVACY_POLICY = """Swoll reads sleep, resting heart rate and heart rate variability to judge how recovered you are before a workout. It reads heart rate and steps for the daily summary below, and shows steps on the Today screen. It reads body weight to set starting weights and estimate calories, and shows your body weight, BMI and body fat on the Progress screen. Body fat stays on this phone.

Swoll writes each finished workout as an exercise session with active and total calories, so it shows up alongside your other activity.

A daily summary (sleep minutes, resting heart rate, HRV, average heart rate, steps, weight) is stored on this phone and synced to your own Supabase project when you sign in to sync. The same summary is sent to the AI coach (Anthropic's Claude API, using your own API key) when you ask it for advice.

Nothing is sold or shared with anyone else. You can revoke any permission at any time in Health Connect."""
    }
}
